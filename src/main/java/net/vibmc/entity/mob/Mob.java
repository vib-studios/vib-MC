package net.vibmc.entity.mob;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.attribute.Attribute;
import com.github.retrooper.packetevents.protocol.attribute.Attributes;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.EntityPositionData;
import com.github.retrooper.packetevents.protocol.entity.pose.EntityPose;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.Equipment;
import com.github.retrooper.packetevents.protocol.player.EquipmentSlot;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.protocol.vector.positionpath.LinearPositionPath;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityAnimation;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityEquipment;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityStatus;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityTeleport;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityVelocity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnLivingEntity;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerUpdateAttributes;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.BlockDrops;
import net.vibmc.world.Blocks;
import net.vibmc.world.Effects;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * A living, ticked mob. Mobs are authoritative server-side entities that are made visible to
 * nearby players through PacketEvents spawn/move/metadata packets. They have simple but real
 * survival behaviour: target selection, chasing, wandering, melee/ranged attacks, special
 * abilities, and loot drops handed to the killer (the server has no item entities yet).
 */
public class Mob extends Entity {
    private static final Random RANDOM = new Random();
    private static final double VIEW_RADIUS = 48.0;
    private static final double VIEW_RADIUS_SQ = VIEW_RADIUS * VIEW_RADIUS;
    private static final int DESPAWN_DISTANCE_SQ = 80 * 80;
    private static final int DESPAWN_TICKS = 400;
    private static final double MOB_RADIUS = 0.3;
    private static final double FLYING_RADIUS = 0.45;
    private static final double MOB_HEIGHT = 1.8;
    private static final double ENDERMAN_HEIGHT = 2.9;
    private static final double MOB_EYE_HEIGHT = 1.6;
    private static final double ENDERMAN_EYE_HEIGHT = 2.55;
    private static final double COLLISION_STEP = 0.2;
    private static final double LINE_OF_SIGHT_STEP = 0.25;
    private static final double PASSIVE_FLEE_SPEED = 1.4;
    private static final int PASSIVE_FLEE_TICKS = 80;
    private static final int PASSIVE_CALM_TICKS = 100;

    private final MobType type;
    private final Set<UUID> viewers = new HashSet<>();
    private double homeX, homeY, homeZ;

    private ServerPlayer target;
    private ServerPlayer killer;
    private ServerPlayer fleeTarget;
    private int fleeTicks;
    private int calmTicks;
    private int thinkTimer;
    private int attackCooldown;
    private int ambientTimer;
    private int explodeFuse = -1;
    private int hissTimer;
    private int teleportCooldown;
    private int hurtCooldown;
    private int despawnTicks;
    private int fireTicks;
    private int environmentDamageTimer;
    private int grazeTimer = 100 + RANDOM.nextInt(200);
    private int idleLookTimer = 40 + RANDOM.nextInt(80);
    private float headYaw;
    private double verticalVelocity;
    private int strafeDirection = RANDOM.nextBoolean() ? 1 : -1;
    private boolean provoked;
    private ServerPlayer provoker;
    private boolean onFire;
    private double lastBroadcastX, lastBroadcastY, lastBroadcastZ;
    private float lastBroadcastYaw, lastBroadcastPitch, lastBroadcastHeadYaw;

    public Mob(World world, MobType type, double x, double y, double z) {
        super(world);
        if (type == null) throw new IllegalArgumentException("mob type cannot be null");
        this.type = type;
        setPosition(x, y, z);
        setRotation((float) (RANDOM.nextDouble() * 360.0), 0.0f);
        this.headYaw = this.yaw;
        this.maxHealth = type.maxHealth();
        this.health = type.maxHealth();
        this.homeX = x;
        this.homeY = y;
        this.homeZ = z;
        this.lastBroadcastX = x;
        this.lastBroadcastY = y;
        this.lastBroadcastZ = z;
        this.lastBroadcastYaw = this.yaw;
        this.ambientTimer = 40 + RANDOM.nextInt(60);
    }

    public MobType type() { return type; }

    /** Number of air blocks needed above the floor to spawn a type without trapping it. */
    public static int requiredHeadroom(MobType type) {
        return type == MobType.ENDERMAN ? 3 : 2;
    }

    @Override
    public boolean isPlayer() { return false; }

    /** Applies damage from a player and routes the client feedback packets. */
    public boolean hurt(float amount, ServerPlayer attacker) {
        if (!isAlive() || isInvulnerable() || amount <= 0 || !Float.isFinite(amount) || hurtCooldown > 0) return false;
        hurtCooldown = 10;
        if (attacker != null) {
            killer = attacker;
            if (type.behavior() == MobType.Behavior.PASSIVE) {
                // A hit starts a short panic, not a permanent vendetta. The attacker is still
                // remembered as the killer for drops after the animal has calmed down.
                fleeTarget = attacker;
                fleeTicks = PASSIVE_FLEE_TICKS + RANDOM.nextInt(40);
                calmTicks = 0;
            }
            // An enderman that is hit stays angry, even if the player later looks away.
            if (type.behavior() == MobType.Behavior.TELEPORT) {
                provoked = true;
                provoker = attacker;
                target = attacker;
            }
        }
        damage(amount);
        Effects.hurtFlash(world, x, y, z, entityId, yaw);
        if (type.hurtSound() != null) {
            Effects.sound(world, x, y, z, type.hurtSound(), SoundCategory.HOSTILE, 1.0f, 1.0f);
        }
        if (isAlive()) sendHealth();
        if (isAlive() && type.behavior() == MobType.Behavior.TELEPORT && teleportCooldown <= 0) {
            teleportAwayFrom(attacker);
        }
        if (!isAlive() && killer != null && type.hostile()) {
            killer.addExhaustion(0.1f);
        }
        return true;
    }

    @Override
    protected void onDeath() {
        broadcastNear(viewer -> new WrapperPlayServerEntityStatus(entityId, Effects.STATUS_DEATH));
        if (type.deathSound() != null) {
            Effects.sound(world, x, y, z, type.deathSound(), SoundCategory.HOSTILE, 1.0f, 1.0f);
        }
        giveDrops();
        if (type.behavior() == MobType.Behavior.EXPLOSIVE && explodeFuse >= 0) {
            explode();
        }
        destroyForAllViewers();
        if (world != null) world.removeEntity(this);
    }

    @Override
    public void tick() {
        if (!alive || world == null) return;
        if (attackCooldown > 0) attackCooldown--;
        if (teleportCooldown > 0) teleportCooldown--;
        if (hurtCooldown > 0) hurtCooldown--;
        tickFleeTimers();
        if (ambientTimer-- <= 0) {
            ambientTimer = 80 + RANDOM.nextInt(120);
            if (type.ambientSound() != null) {
                Effects.sound(world, x, y, z, type.ambientSound(), SoundCategory.HOSTILE, 0.6f, 1.0f);
            }
        }

        updateEnvironment();
        if (!alive) return;
        List<ServerPlayer> players = playersInWorld();
        updateTarget(players);
        if (explodeFuse > 0) {
            tickExplosion();
            if (!alive) return;
        } else {
            move();
            updateIdleLook();
            attack();
        }
        tickGraze();
        tickGravity();
        updateVisibility(players);
        if (!alive) return;
        broadcastMovement();
    }

    // -- AI ------------------------------------------------------------------------------

    /**
     * No-arg form kept for callers (and lifecycle regressions) that drive a single AI tick
     * without the frame's player snapshot. Tick() passes its own snapshot to the overload below
     * so target and visibility use the same view of the world.
     */
    private void updateTarget() {
        updateTarget(playersInWorld());
    }

    private void updateTarget(List<ServerPlayer> players) {
        if (thinkTimer-- > 0 && target != null && target.isAlive()
                && target.getWorld() == world && distanceSq(target) < followRangeSq() * 1.5
                && (type.behavior() != MobType.Behavior.TELEPORT
                    || (provoked && target == provoker))) {
            return;
        }
        thinkTimer = 10 + RANDOM.nextInt(10);

        // Endermen stay angry only at the player who hurt or stared at them. Forgetting that
        // player makes them neutral again instead of retaliating against whoever is closest.
        if (type.behavior() == MobType.Behavior.TELEPORT) {
            if (provoked && (provoker == null || !provoker.isAlive()
                    || provoker.getWorld() != world
                    || distanceSq(provoker) > followRangeSq() * 1.5
                    || !hasLineOfSight(provoker))) {
                provoked = false;
                provoker = null;
            }
            if (provoked) {
                target = provoker;
                return;
            }
            target = null;
            for (ServerPlayer player : players) {
                if (player.getGameModeEnum() == net.vibmc.player.GameMode.SPECTATOR
                        || player.getGameModeEnum() == net.vibmc.player.GameMode.CREATIVE) continue;
                if (distanceSq(player) > 16 * 16 || !isLookingAtMe(player)) continue;
                provoked = true;
                provoker = player;
                target = player;
                Effects.sound(world, x, y, z, Sounds.ENTITY_ENDERMAN_STARE,
                        SoundCategory.HOSTILE, 1.0f, 1.0f);
                return;
            }
            return;
        }

        target = null;
        // Passive animals do not hunt players; they only flee from a threat.
        if (type.behavior() == MobType.Behavior.PASSIVE) return;

        double best = followRangeSq();
        for (ServerPlayer player : players) {
            if (player.getGameModeEnum() == net.vibmc.player.GameMode.SPECTATOR
                    || player.getGameModeEnum() == net.vibmc.player.GameMode.CREATIVE) continue;
            double d = distanceSq(player);
            if (d < best) {
                best = d;
                target = player;
            }
        }
    }

    /**
     * Eye contact means the player's crosshair ray actually passes through the Enderman's eyes,
     * not merely that the mob is somewhere in front of the player. A wide cone made almost every
     * nearby player provoke one, so require the ray to come within a quarter block of the eye
     * point instead.
     */
    private boolean isLookingAtMe(ServerPlayer player) {
        if (player == null || player.isSneaking() || !hasLineOfSight(player)) return false;
        double yaw = Math.toRadians(player.getYaw());
        double pitch = Math.toRadians(player.getPitch());
        double cosPitch = Math.cos(pitch);
        double dx = -Math.sin(yaw) * cosPitch;
        double dy = -Math.sin(pitch);
        double dz = Math.cos(yaw) * cosPitch;

        double tx = x - player.getX();
        double ty = y + mobEyeHeight() - (player.getY() + 1.62);
        double tz = z - player.getZ();
        double along = tx * dx + ty * dy + tz * dz;
        if (along <= 0) return false;
        double closestX = player.getX() + dx * along - x;
        double closestY = player.getY() + 1.62 + dy * along - (y + mobEyeHeight());
        double closestZ = player.getZ() + dz * along - z;
        double miss = closestX * closestX + closestY * closestY + closestZ * closestZ;
        return miss <= 0.25 * 0.25;
    }

    private double followRangeSq() {
        double range = type.followRange();
        return range * range;
    }

    /**
     * Players, unlike the global online registry, are authoritative members of a world. Using
     * the world list also drops stale viewers when a player quits or changes dimension.
     */
    private List<ServerPlayer> playersInWorld() {
        if (world == null) return Collections.emptyList();
        return world.playersInWorld();
    }

    private double distanceSq(ServerPlayer player) {
        double dx = player.getX() - x;
        double dy = player.getY() - y;
        double dz = player.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /**
     * Melee, projectiles, explosions, and Enderman eye contact all need a clear path. Sample the
     * segment between eye positions so a two-block wall cannot be ignored just because the
     * horizontal distance is short.
     */
    private boolean hasLineOfSight(ServerPlayer player) {
        if (player == null || player.getWorld() != world) return false;
        double sx = x, sy = y + mobEyeHeight(), sz = z;
        double tx = player.getX(), ty = player.getY() + 1.62, tz = player.getZ();
        double dx = tx - sx, dy = ty - sy, dz = tz - sz;
        int steps = (int) Math.ceil(Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.abs(dz))
                / LINE_OF_SIGHT_STEP);
        if (steps < 2) return true;
        steps = Math.min(steps, 256);
        for (int step = 1; step < steps; step++) {
            double fraction = (double) step / steps;
            if (isSolid(sx + dx * fraction, sy + dy * fraction, sz + dz * fraction)) return false;
        }
        return true;
    }

    private void move() {
        double mx = 0, mz = 0;
        if (target != null && type.hostile()) {
            double dx = target.getX() - x;
            double dz = target.getZ() - z;
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 0.001) {
                boolean ranged = type.behavior() == MobType.Behavior.RANGED
                        || type.behavior() == MobType.Behavior.DRAGON;
                if (ranged) {
                    // Ranged mobs kite: retreat when crowded, close in when too far, and
                    // strafe at mid range so they keep firing instead of hugging the player.
                    if (len < 7.0) {
                        mx = -dx / len * type.moveSpeed();
                        mz = -dz / len * type.moveSpeed();
                    } else if (len > 12.0) {
                        mx = dx / len * type.moveSpeed();
                        mz = dz / len * type.moveSpeed();
                    } else {
                        mx = -dz / len * type.moveSpeed() * 0.6 * strafeDirection;
                        mz = dx / len * type.moveSpeed() * 0.6 * strafeDirection;
                    }
                } else if (len > 1.6) {
                    mx = dx / len * type.moveSpeed();
                    mz = dz / len * type.moveSpeed();
                }
            }
        } else if (type.behavior() == MobType.Behavior.PASSIVE) {
            // Only a hit animal flees. Proximity alone does not start a panic, so walking past
            // an unhurt sheep leaves it alone; a hit one still runs for a few seconds.
            ServerPlayer threat = passiveThreat();
            if (threat != null) {
                double dx = x - threat.getX();
                double dz = z - threat.getZ();
                double len = Math.sqrt(dx * dx + dz * dz);
                if (len > 0.001) {
                    mx = dx / len * type.moveSpeed() * PASSIVE_FLEE_SPEED;
                    mz = dz / len * type.moveSpeed() * PASSIVE_FLEE_SPEED;
                }
            } else if (RANDOM.nextInt(80) == 0) {
                double angle = RANDOM.nextDouble() * Math.PI * 2;
                mx = Math.cos(angle) * type.moveSpeed();
                mz = Math.sin(angle) * type.moveSpeed();
            }
        }

        // Keep natural spawns from wandering to the other side of the world, but never let the
        // correction turn into a faster-than-normal sprint back home.
        double homeDx = x - homeX, homeDz = z - homeZ;
        double homeDistanceSq = homeDx * homeDx + homeDz * homeDz;
        if (homeDistanceSq > 64 * 64 && target == null) {
            double homeDistance = Math.sqrt(homeDistanceSq);
            double pull = Math.min(type.moveSpeed(), homeDistance * 0.01);
            mx -= homeDx / homeDistance * pull;
            mz -= homeDz / homeDistance * pull;
        }

        if (mx != 0 || mz != 0) {
            moveHorizontal(mx, mz);
            double targetYaw = Math.toDegrees(Math.atan2(-mx, mz));
            this.yaw = lerpAngle(this.yaw, (float) targetYaw, 0.2f);
            this.headYaw = lerpAngle(this.headYaw, (float) targetYaw, 0.3f);
            if (RANDOM.nextInt(40) == 0) strafeDirection = -strafeDirection;
        }

        if (target != null && type.flying()) {
            double dy = target.getY() + 2.0 - y;
            y += Math.max(-0.05, Math.min(0.05, dy * 0.02));
        }
    }

    /** Panic decays so a passive mob does not run from the same player forever. */
    private void tickFleeTimers() {
        if (fleeTarget != null && (!fleeTarget.isAlive() || fleeTarget.getWorld() != world)) {
            fleeTarget = null;
            fleeTicks = 0;
        }
        if (fleeTicks > 0 && --fleeTicks == 0) {
            fleeTarget = null;
            calmTicks = PASSIVE_CALM_TICKS + RANDOM.nextInt(40);
        }
        if (calmTicks > 0) calmTicks--;
    }

    /**
     * Only damage starts a panic. Proximity is deliberately ignored; the timer simply keeps a
     * hit animal running briefly and then lets it calm down.
     */
    private ServerPlayer passiveThreat() {
        if (calmTicks > 0) return null;
        if (fleeTicks > 0 && fleeTarget != null && fleeTarget.isAlive()
                && fleeTarget.getWorld() == world) {
            return fleeTarget;
        }
        return null;
    }

    /** Radius-aware movement with swept steps, axis separation, and a single-block step-up. */
    private void moveHorizontal(double mx, double mz) {
        int steps = Math.max(1,
                (int) Math.ceil(Math.max(Math.abs(mx), Math.abs(mz)) / COLLISION_STEP));
        double stepX = mx / steps, stepZ = mz / steps;
        for (int step = 0; step < steps; step++) {
            if (!moveHorizontalStep(stepX, stepZ)) break;
        }
    }

    private boolean moveHorizontalStep(double mx, double mz) {
        double nx = x + mx, nz = z + mz;
        if (canOccupy(nx, y, nz)) {
            x = nx;
            z = nz;
            return true;
        }
        if (!type.flying() && hasSupportAt(y) && canOccupy(x, y + 1.0, z)
                && canOccupy(nx, y + 1.0, nz)) {
            x = nx;
            y += 1.0;
            z = nz;
            verticalVelocity = 0;
            onGround = true;
            return true;
        }
        boolean moved = false;
        if (mx != 0 && canOccupy(nx, y, z)) {
            x = nx;
            moved = true;
        }
        if (mz != 0 && canOccupy(x, y, nz)) {
            z = nz;
            moved = true;
        }
        return moved;
    }

    /** Checks the centre and four corners at every block layer the mob's body occupies. */
    private boolean canOccupy(double bx, double by, double bz) {
        double radius = mobRadius();
        double[] offsets = {-radius, 0.0, radius};
        int startY = (int) Math.floor(by + 0.001);
        int endY = (int) Math.floor(by + mobHeight() - 0.001);
        for (int blockY = startY; blockY <= endY; blockY++) {
            double sampleY = blockY + 0.5;
            for (double ox : offsets) {
                for (double oz : offsets) {
                    if (isSolid(bx + ox, sampleY, bz + oz)) return false;
                }
            }
        }
        return true;
    }

    private boolean hasSupportAt(double by) {
        double radius = mobRadius();
        double checkY = by - 0.01;
        if (isSolid(x, checkY, z)) return true;
        for (double ox : new double[]{-radius, radius}) {
            for (double oz : new double[]{-radius, radius}) {
                if (isSolid(x + ox, checkY, z + oz)) return true;
            }
        }
        return false;
    }

    private double mobRadius() {
        return type.flying() ? FLYING_RADIUS : MOB_RADIUS;
    }

    /** Endermen are three blocks tall, so a two-block doorway is not a valid opening. */
    private double mobHeight() {
        return type == MobType.ENDERMAN ? ENDERMAN_HEIGHT : MOB_HEIGHT;
    }

    private double mobEyeHeight() {
        return type == MobType.ENDERMAN ? ENDERMAN_EYE_HEIGHT : MOB_EYE_HEIGHT;
    }

    private void tickGravity() {
        if (type.flying()) {
            verticalVelocity = 0;
            return;
        }
        int floorY = (int) Math.floor(y - 0.05);
        if (hasSupportAt(y) && y <= floorY + 1.02) {
            y = floorY + 1.0;
            verticalVelocity = 0;
            onGround = true;
            return;
        }
        onGround = false;
        verticalVelocity = Math.max(-1.2, verticalVelocity - 0.08);
        double nextY = Math.max(-64, y + verticalVelocity);
        int nextFloorY = (int) Math.floor(nextY - 0.05);
        if (verticalVelocity < 0 && hasSupportAt(nextY) && nextY <= nextFloorY + 1.0) {
            y = nextFloorY + 1.0;
            verticalVelocity = 0;
            onGround = true;
        } else {
            y = nextY;
        }
    }

    private boolean isSolid(double bx, double by, double bz) {
        WrappedBlockState state = world.getBlockAt((int) Math.floor(bx), (int) Math.floor(by),
                (int) Math.floor(bz));
        return blocksMovement(state);
    }

    /**
     * Undead mobs burn in daylight. Endermen, as in vanilla, are hurt by rain and by standing
     * in water; an exogenous hit must not mark a player as their provoker.
     */
    private void updateEnvironment() {
        boolean exposed = world.environment() == WorldEnvironment.OVERWORLD
                && world.getHighestBlockY((int) Math.floor(x), (int) Math.floor(z)) < y;
        if (type == MobType.ENDERMAN) {
            boolean inWater = Blocks.isNamed(world.getBlockAt((int) Math.floor(x),
                    (int) Math.floor(y + 0.5), (int) Math.floor(z)), "water");
            boolean inRain = exposed && !"clear".equals(world.weatherSystem().weather());
            if (inWater || inRain) {
                if (++environmentDamageTimer >= 20) {
                    environmentDamageTimer = 0;
                    hurt(1.0f, null);
                }
            } else {
                environmentDamageTimer = 0;
            }
            return;
        }

        boolean undead = type == MobType.ZOMBIE || type == MobType.SKELETON;
        boolean daylightBurn = exposed && world.timeSystem().timeOfDay() < 12000
                && "clear".equals(world.weatherSystem().weather());
        if (undead && daylightBurn) {
            setOnFire(true);
            if (++fireTicks % 20 == 0) hurt(1.0f, null);
        } else {
            fireTicks = 0;
            if (onFire) setOnFire(false);
        }
    }

    /** Idle mobs occasionally glance away from the direction their body is facing. */
    private void updateIdleLook() {
        if (target != null) {
            headYaw = lerpAngle(headYaw, yaw, 0.3f);
            return;
        }
        if (idleLookTimer-- > 0) return;
        idleLookTimer = 60 + RANDOM.nextInt(120);
        headYaw = lerpAngle(yaw, (float) (RANDOM.nextDouble() * 360.0), 1.0f);
        broadcastHeadLook();
    }

    /** Sheep and cows graze the grass under them down to dirt and eat it. */
    private void tickGraze() {
        if (type != MobType.SHEEP && type != MobType.COW) return;
        if (grazeTimer-- > 0 || !onGround) return;
        grazeTimer = 200 + RANDOM.nextInt(200);
        int bx = (int) Math.floor(x), by = (int) Math.floor(y) - 1, bz = (int) Math.floor(z);
        if (!Blocks.same(world.getBlockAt(bx, by, bz), Blocks.state("grass_block"))) return;
        world.setBlockAndUpdate(bx, by, bz, Blocks.state("dirt"));
        Effects.sound(world, x, y, z, Sounds.ENTITY_GENERIC_EAT, SoundCategory.NEUTRAL, 0.8f, 1.0f);
    }

    private void attack() {
        if (attackCooldown > 0 || target == null || !hasLineOfSight(target)) return;
        // Endermen are neutral until damage or unobstructed eye contact actually provokes them.
        // A stale target must never let them swing on a player who never angered them.
        if (type.behavior() == MobType.Behavior.TELEPORT
                && (!provoked || provoker == null || target != provoker)) return;
        double d = distanceSq(target);
        if (type.behavior() == MobType.Behavior.RANGED || type.behavior() == MobType.Behavior.DRAGON) {
            if (d > 256 || d < 4) return;
            startAttackCooldown();
            Effects.swing(world, x, y, z, entityId, InteractionHand.MAIN_HAND);
            fireProjectile();
            return;
        }
        if (d > 4.0) return;
        // Creepers have no melee damage of their own: their attack is the fuse.
        if (type.behavior() == MobType.Behavior.EXPLOSIVE) {
            if (explodeFuse < 0) {
                explodeFuse = 30;
                hissTimer = 0;
                // The creeper was primed by getting close to this player, so that player is the
                // killer even though they never landed a direct hit.
                killer = target;
                // The fuse state is what actually expands the creeper model on the client;
                // without this metadata the client only sees the sound and never swells.
                broadcastMetadata();
                Effects.sound(world, x, y, z, Sounds.ENTITY_CREEPER_PRIMED, SoundCategory.HOSTILE, 1.0f, 1.0f);
            }
            return;
        }
        if (type.attackDamage() <= 0) return;
        // Start the cooldown even when the player has invulnerability frames. Without this, a
        // blocked hit retries every tick and spams swings as soon as the frames expire.
        startAttackCooldown();
        float damage = type.attackDamage();
        Effects.swing(world, x, y, z, entityId, InteractionHand.MAIN_HAND);
        if (target.hurt(damage, net.vibmc.entity.DamageSource.MOB, type.displayName())) {
            knockback(target, 0.35, 0.32);
        }
    }

    /**
     * Pushes a player away both authoritatively and on the client. Sending only a velocity packet
     * leaves the server position unchanged, which makes knockback look absent a tick later.
     */
    private void knockback(ServerPlayer player, double horizontal, double vertical) {
        double dx = player.getX() - x, dz = player.getZ() - z;
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 0.001) {
            dx = Math.cos(Math.toRadians(yaw));
            dz = Math.sin(Math.toRadians(yaw));
            length = 1.0;
        }
        double kx = dx / length * horizontal, kz = dz / length * horizontal;
        double moved = 1.0;
        while (moved >= 0.25) {
            double nx = player.getX() + kx * moved;
            double nz = player.getZ() + kz * moved;
            if (!playerBlocked(nx, player.getY(), nz)) {
                player.setPosition(nx, player.getY(), nz);
                break;
            }
            moved -= 0.25;
        }
        if (player.getUser() != null) {
            player.getUser().sendPacket(new WrapperPlayServerEntityVelocity(player.getEntityId(),
                    new Vector3d(kx, vertical, kz)));
        }
    }

    private boolean playerBlocked(double bx, double by, double bz) {
        for (double ox : new double[]{-0.3, 0.0, 0.3}) {
            for (double oz : new double[]{-0.3, 0.0, 0.3}) {
                if (isSolid(bx + ox, by + 0.1, bz + oz)) return true;
                if (isSolid(bx + ox, by + 1.6, bz + oz)) return true;
            }
        }
        return false;
    }

    /** Cooldown is set one tick higher because {@link #tick()} decrements it before attacking. */
    private void startAttackCooldown() {
        attackCooldown = Math.max(1, type.attackInterval()) + 1;
    }

    private void fireProjectile() {
        if (target == null) return;
        MobProjectile projectile = new MobProjectile(world, this, target,
                projectileType(), type.attackDamage());
        world.addEntity(projectile);
        MobProjectile.spawnToViewers(projectile);
        if (type.entityType() == com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.BLAZE) {
            Effects.sound(world, x, y, z, com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_BLAZE_SHOOT,
                    SoundCategory.HOSTILE, 1.0f, 1.0f);
        } else if (type.entityType() == com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.GHAST) {
            Effects.sound(world, x, y, z, com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_GHAST_SHOOT,
                    SoundCategory.HOSTILE, 1.0f, 1.0f);
        } else if (type == MobType.ENDER_DRAGON) {
            Effects.sound(world, x, y, z,
                    com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_ENDER_DRAGON_SHOOT,
                    SoundCategory.HOSTILE, 1.0f, 1.0f);
        }
    }

    private com.github.retrooper.packetevents.protocol.entity.type.EntityType projectileType() {
        if (type == MobType.BLAZE) {
            return com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.SMALL_FIREBALL;
        }
        if (type == MobType.GHAST) {
            return com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.FIREBALL;
        }
        if (type == MobType.ENDER_DRAGON) {
            return com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.DRAGON_FIREBALL;
        }
        return com.github.retrooper.packetevents.protocol.entity.type.EntityTypes.ARROW;
    }

    private void tickExplosion() {
        explodeFuse--;
        if (explodeFuse <= 0) {
            die();
            return;
        }
        if (++hissTimer % 4 == 0) {
            Effects.sound(world, x, y, z,
                    com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_CREEPER_PRIMED,
                    SoundCategory.HOSTILE, 0.5f, 1.0f);
        }
    }

    private void explode() {
        double radius = 3.0;
        // Damage is resolved before terrain is removed so a wall that protected a player stays
        // meaningful for this blast. Players live in the world entity list, so this works without
        // a global server instance.
        for (net.vibmc.entity.Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (!player.isAlive() || player.getWorld() != world || !hasLineOfSight(player)) continue;
            double dx = player.getX() - x, dy = player.getY() - y, dz = player.getZ() - z;
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (distance > radius) continue;
            float damage = (float) Math.max(1.0, 8.0 * (1.0 - distance / radius));
            if (player.hurt(damage, net.vibmc.entity.DamageSource.EXPLOSION, type.displayName())) {
                knockback(player, 0.6 + damage / 8.0 * 0.6, 0.5);
            }
        }
        breakBlocks(radius);
        Effects.sound(world, x, y, z,
                com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_GENERIC_EXPLODE,
                SoundCategory.HOSTILE, 1.0f, 1.0f);
    }

    /** Clears a sphere of ordinary blocks; bedrock and portals survive the blast. */
    private void breakBlocks(double radius) {
        int minX = (int) Math.floor(x - radius), maxX = (int) Math.floor(x + radius);
        int minY = Math.max(0, (int) Math.floor(y - radius));
        int maxY = Math.min(255, (int) Math.floor(y + radius));
        int minZ = (int) Math.floor(z - radius), maxZ = (int) Math.floor(z + radius);
        double radiusSq = radius * radius;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int by = minY; by <= maxY; by++) {
                for (int bz = minZ; bz <= maxZ; bz++) {
                    double dx = bx + 0.5 - x, dy = by + 0.5 - y, dz = bz + 0.5 - z;
                    if (dx * dx + dy * dy + dz * dz > radiusSq) continue;
                    WrappedBlockState state = world.getBlockAt(bx, by, bz);
                    if (state == null || Blocks.inTag(state, BlockTags.AIR) || (state != null && state.isFluid())
                            || Blocks.isNamed(state, "bedrock") || Blocks.isNamed(state, "end_portal")
                            || Blocks.isNamed(state, "nether_portal")) continue;
                    net.vibmc.world.BlockInteractionService.dropContainerContents(world, bx, by, bz);
                    BlockDrops.spawnDrop(world, bx, by, bz, state, null, null);
                    world.setBlockAndUpdate(bx, by, bz, Blocks.state("air"));
                }
            }
        }
    }

    private void teleportAwayFrom(ServerPlayer attacker) {
        teleportCooldown = 40;
        // Capture the audience before moving. Broadcasting by the *new* position would skip
        // players who watched the old spot, leaving the enderman visually stuck there.
        List<ServerPlayer> previousViewers = new ArrayList<>();
        for (ServerPlayer player : playersInWorld()) {
            if (viewers.contains(player.getUuid()) && player.getUser() != null) previousViewers.add(player);
        }

        double angle = RANDOM.nextDouble() * Math.PI * 2;
        double distance = 4 + RANDOM.nextDouble() * 8;
        double nx = x + Math.cos(angle) * distance;
        double nz = z + Math.sin(angle) * distance;
        int ny = world.findSafeSpawnY((int) Math.floor(nx), (int) Math.floor(nz));
        setPositionAndRotation(nx, ny, nz, (float) (RANDOM.nextDouble() * 360.0), 0.0f);
        this.headYaw = this.yaw;

        for (ServerPlayer viewer : previousViewers) {
            viewer.getUser().sendPacket(absoluteMovePacket(viewer));
            if (distanceSq(viewer) > VIEW_RADIUS_SQ) {
                viewer.getUser().sendPacket(new WrapperPlayServerDestroyEntities(entityId));
                viewers.remove(viewer.getUuid());
            }
        }
        // Players around the destination may never have seen the old position; spawn it for
        // them instead of sending a teleport for an entity they do not know about.
        for (ServerPlayer player : playersInWorld()) {
            if (viewers.contains(player.getUuid()) || player.getUser() == null) continue;
            if (distanceSq(player) > VIEW_RADIUS_SQ) continue;
            spawnTo(player);
            viewers.add(player.getUuid());
        }

        lastBroadcastX = x;
        lastBroadcastY = y;
        lastBroadcastZ = z;
        lastBroadcastYaw = yaw;
        lastBroadcastPitch = pitch;
        lastBroadcastHeadYaw = headYaw;
        if (attacker != null) {
            Effects.sound(world, x, y, z,
                    com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_ENDERMAN_TELEPORT,
                    SoundCategory.HOSTILE, 1.0f, 1.0f);
        }
    }

    private void setOnFire(boolean value) {
        if (onFire == value) return;
        onFire = value;
        broadcastMetadata();
    }

    // -- Visibility and packets ----------------------------------------------------------

    /** No-arg compatibility entry point; see {@link #updateTarget()} for why it is retained. */
    private void updateVisibility() {
        updateVisibility(playersInWorld());
    }

    private void updateVisibility(List<ServerPlayer> players) {
        Set<UUID> present = new HashSet<>(players.size() * 2);
        double nearestSq = Double.MAX_VALUE;
        for (ServerPlayer player : players) {
            present.add(player.getUuid());
            double dSq = distanceSq(player);
            if (dSq < nearestSq) nearestSq = dSq;
            boolean shouldSee = dSq <= VIEW_RADIUS_SQ;
            if (shouldSee && !viewers.contains(player.getUuid()) && player.getUser() != null) {
                boolean firstViewer = viewers.isEmpty();
                spawnTo(player);
                viewers.add(player.getUuid());
                if (firstViewer) {
                    resetBroadcastBaseline();
                }
            } else if (!shouldSee && viewers.contains(player.getUuid())) {
                if (player.getUser() != null) {
                    player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(entityId));
                }
                viewers.remove(player.getUuid());
            }
        }
        // A viewer whose player has quit or changed dimension is not in the world list any more.
        // Leaving those UUIDs behind is what used to keep mobs alive forever.
        viewers.removeIf(uuid -> !present.contains(uuid));

        // Ordinary mobs expire once no player remains nearby, even if a stale viewer or a lost
        // target kept them "interesting" before. The Ender Dragon belongs to the dimension.
        boolean busy = explodeFuse >= 0 || fleeTicks > 0
                || (target != null && target.isAlive() && target.getWorld() == world);
        if (!busy && type != MobType.ENDER_DRAGON
                && nearestSq > DESPAWN_DISTANCE_SQ) {
            despawnTicks++;
            if (despawnTicks > DESPAWN_TICKS) despawn();
        } else {
            despawnTicks = 0;
        }
    }



    private void despawn() {
        alive = false;
        destroyForAllViewers();
        if (world != null) world.removeEntity(this);
    }

    private void spawnTo(ServerPlayer player) {
        User user = player.getUser();
        ClientVersion version = user.getClientVersion();
        List<EntityData<?>> metadata = metadata(version);
        Vector3d position = new Vector3d(x, y, z);
        Vector3d velocity = new Vector3d(0, 0, 0);
        if (version.isNewerThanOrEquals(ClientVersion.V_1_19)) {
            // Spawn Living Entity was removed in 1.19. Modern clients use Spawn Entity for every
            // living mob and take health/flags from a separate metadata packet.
            user.sendPacket(new WrapperPlayServerSpawnEntity(entityId, Optional.of(uuid),
                    type.entityType(), position, pitch, yaw, headYaw, 0, Optional.of(velocity)));
            user.sendPacket(new WrapperPlayServerEntityMetadata(entityId, metadata));
        } else {
            user.sendPacket(new WrapperPlayServerSpawnLivingEntity(entityId, uuid, type.entityType(),
                    position, yaw, pitch, headYaw, velocity, metadata));
        }
        if (type.mainHandItem() != null) {
            user.sendPacket(new WrapperPlayServerEntityEquipment(entityId,
                    Collections.singletonList(new Equipment(EquipmentSlot.MAIN_HAND,
                            ItemStack.builder().type(type.mainHandItem()).amount(1).build()))));
        }
        user.sendPacket(attributesPacket(version));
    }

    private void destroyForAllViewers() {
        for (ServerPlayer player : playersInWorld()) {
            if (viewers.contains(player.getUuid()) && player.getUser() != null) {
                player.getUser().sendPacket(new WrapperPlayServerDestroyEntities(entityId));
            }
        }
        viewers.clear();
    }

    private void resetBroadcastBaseline() {
        lastBroadcastX = x;
        lastBroadcastY = y;
        lastBroadcastZ = z;
        lastBroadcastYaw = yaw;
        lastBroadcastPitch = pitch;
        lastBroadcastHeadYaw = headYaw;
    }

    private void broadcastMovement() {
        double dx = x - lastBroadcastX;
        double dy = y - lastBroadcastY;
        double dz = z - lastBroadcastZ;
        boolean moved = Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 0.0001;
        boolean rotated = Math.abs(yaw - lastBroadcastYaw) + Math.abs(pitch - lastBroadcastPitch) > 0.5f;
        if (!moved && !rotated) return;
        double deltaSq = dx * dx + dy * dy + dz * dz;
        final boolean teleport = deltaSq > 64 * 64;
        final double fdx = dx, fdy = dy, fdz = dz;
        broadcastNear(viewer -> {
            if (teleport) {
                return absoluteMovePacket(viewer);
            }
            return new WrapperPlayServerEntityRelativeMove(entityId, fdx, fdy, fdz, onGround);
        });
        if (rotated) {
            broadcastNear(viewer -> new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRotation(
                    entityId, yaw, pitch, onGround));
        }
        if (Math.abs(headYaw - lastBroadcastHeadYaw) > 0.5f) broadcastHeadLook();
        lastBroadcastX = x;
        lastBroadcastY = y;
        lastBroadcastZ = z;
        lastBroadcastYaw = yaw;
        lastBroadcastPitch = pitch;
    }

    private void broadcastHeadLook() {
        broadcastNear(viewer -> new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityHeadLook(
                entityId, headYaw));
        lastBroadcastHeadYaw = headYaw;
    }

    private void broadcastMetadata() {
        broadcastNear(viewer -> new WrapperPlayServerEntityMetadata(entityId,
                metadata(viewer.getUser().getClientVersion())));
    }

    private void sendHealth() {
        broadcastNear(viewer -> new WrapperPlayServerEntityMetadata(entityId,
                healthMetadata(viewer.getUser().getClientVersion())));
    }

    private List<EntityData<?>> metadata(ClientVersion version) {
        List<EntityData<?>> data = new ArrayList<>();
        byte flags = onFire ? (byte) 0x01 : (byte) 0;
        data.add(new EntityData<>(0, EntityDataTypes.BYTE, flags));
        if (version.isOlderThan(ClientVersion.V_1_9)) {
            data.add(new EntityData<>(1, EntityDataTypes.SHORT, (short) 300));
        } else {
            data.add(new EntityData<>(1, EntityDataTypes.INT, 300));
            // Pose arrived in 1.14. It tells modern clients the entity is upright, so movement
            // packets animate walking instead of sliding a static model across the ground.
            if (version.isNewerThanOrEquals(ClientVersion.V_1_14)) {
                data.add(new EntityData<>(6, EntityDataTypes.ENTITY_POSE, EntityPose.STANDING));
            }
        }
        data.addAll(healthMetadata(version));
        if (type == MobType.CREEPER) {
            // State: -1 idle, 1 fuse. The client uses this to inflate the model and hiss.
            int state = explodeFuse >= 0 ? 1 : -1;
            if (version.isOlderThan(ClientVersion.V_1_9)) {
                data.add(new EntityData<>(16, EntityDataTypes.BYTE, (byte) state));
            } else {
                data.add(new EntityData<>(creeperStateIndex(version), EntityDataTypes.INT, state));
            }
        }
        return data;
    }

    /**
     * Creeper fields moved from index 12 to 16 when 1.13 reorganised entity metadata. The
     * legacy 1.9-1.12 layout uses a VarInt at index 12, not the modern index 16.
     */
    private static int creeperStateIndex(ClientVersion version) {
        return version.isOlderThan(ClientVersion.V_1_13) ? 12 : 16;
    }

    private List<EntityData<?>> healthMetadata(ClientVersion version) {
        return Collections.singletonList(new EntityData<>(healthIndex(version), EntityDataTypes.FLOAT, health));
    }

    /**
     * Health moved as the base entity layout grew: index 5 before 1.9, 7 from 1.9 through
     * 1.13, 8 once pose was added in 1.14, and 9 from 1.17 once freezing ticks were inserted.
     */
    private static int healthIndex(ClientVersion version) {
        if (version.isOlderThan(ClientVersion.V_1_9)) return 5;
        if (version.isOlderThan(ClientVersion.V_1_14)) return 7;
        if (version.isOlderThan(ClientVersion.V_1_17)) return 8;
        return 9;
    }

    private WrapperPlayServerUpdateAttributes attributesPacket(ClientVersion version) {
        List<WrapperPlayServerUpdateAttributes.Property> properties = new ArrayList<>();
        properties.add(property(Attributes.MAX_HEALTH, maxHealth));
        properties.add(property(Attributes.MOVEMENT_SPEED, type.moveSpeed()));
        properties.add(property(Attributes.FOLLOW_RANGE, type.followRange()));
        properties.add(property(Attributes.ATTACK_DAMAGE, type.attackDamage()));
        properties.add(property(Attributes.ARMOR, 0.0));
        properties.add(property(Attributes.KNOCKBACK_RESISTANCE, type == MobType.ENDER_DRAGON ? 1.0 : 0.0));
        return new WrapperPlayServerUpdateAttributes(entityId, properties);
    }

    private static WrapperPlayServerUpdateAttributes.Property property(Attribute attribute, double value) {
        return new WrapperPlayServerUpdateAttributes.Property(attribute, value, Collections.emptyList());
    }

    /**
     * Absolute movement has to reset the client's relative-move baseline. Since 1.21.2 the
     * teleport packet no longer does that, so those clients need the dedicated position-sync
     * packet instead; older clients still use the teleport packet.
     */
    private PacketWrapper<?> absoluteMovePacket(ServerPlayer viewer) {
        Vector3d position = new Vector3d(x, y, z);
        ClientVersion version = viewer.getUser() == null ? ClientVersion.getLatest()
                : viewer.getUser().getClientVersion();
        if (version.isNewerThanOrEquals(ClientVersion.V_26_3)) {
            return new WrapperPlayServerEntityPositionSync(entityId,
                    new LinearPositionPath(position), yaw, pitch, onGround);
        }
        if (version.isNewerThanOrEquals(ClientVersion.V_1_21_2)) {
            return new WrapperPlayServerEntityPositionSync(entityId,
                    new EntityPositionData(position, Vector3d.zero(), yaw, pitch), onGround);
        }
        return new WrapperPlayServerEntityTeleport(entityId, position, yaw, pitch, onGround);
    }

    private void broadcastNear(java.util.function.Function<ServerPlayer, PacketWrapper<?>> factory) {
        if (world == null) return;
        net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
        net.vibmc.player.PlayerManager pm = server != null ? server.getPlayerManager() : null;
        double limit = VIEW_RADIUS * VIEW_RADIUS;
        for (UUID id : viewers) {
            ServerPlayer viewer = pm != null ? pm.getPlayer(id) : findViewerInWorld(id);
            if (viewer == null || !viewer.isInWorld() || viewer.getWorld() != world || viewer.getUser() == null) continue;
            double dx = viewer.getX() - x, dy = viewer.getY() - y, dz = viewer.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > limit) continue;
            PacketWrapper<?> packet = factory.apply(viewer);
            if (packet != null) viewer.getUser().sendPacket(packet);
        }
    }

    private ServerPlayer findViewerInWorld(UUID id) {
        if (world == null) return null;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (id.equals(player.getUuid())) return player;
        }
        return null;
    }

    private static float lerpAngle(float current, float target, float factor) {
        float diff = ((target - current + 540) % 360) - 180;
        return current + diff * factor;
    }

    private void giveDrops() {
        // A creeper that explodes after being approached still owes loot even if its killer has
        // left the world. A null owner simply means anybody can pick the drop up immediately.
        UUID owner = killer != null && killer.isAlive() && killer.isInWorld()
                ? killer.getUuid() : null;
        for (MobType.Drop drop : type.drops()) {
            if (drop.chance() < 1.0f && RANDOM.nextFloat() > drop.chance()) continue;
            int count = drop.min() + RANDOM.nextInt(Math.max(1, drop.max() - drop.min() + 1));
            if (count <= 0) continue;
            ItemEntity dropEntity = new ItemEntity(world,
                    ItemStack.builder().type(drop.item()).amount(count).build(),
                    x, y + 0.2, z, owner);
            world.addEntity(dropEntity);
            ItemEntity.spawnToViewers(dropEntity);
        }
        Logger logger = VibMC.getInstance() != null ? VibMC.getInstance().getLogger() : null;
        if (logger != null && owner != null && killer != null) {
            logger.debug("%s dropped loot for %s", type.displayName(), killer.getUsername());
        }
    }

    /** Applies persistent fields to a mob restored from an entity snapshot. */
    public void restoreState(float savedHealth, boolean savedOnGround, boolean savedOnFire,
                             int savedFuse, double savedHomeX, double savedHomeY,
                             double savedHomeZ, boolean savedProvoked) {
        setHealth(savedHealth);
        onGround = savedOnGround;
        onFire = savedOnFire;
        explodeFuse = savedFuse > 0 ? savedFuse : -1;
        hissTimer = 0;
        homeX = savedHomeX;
        homeY = savedHomeY;
        homeZ = savedHomeZ;
        provoked = savedProvoked;
        headYaw = yaw;
        lastBroadcastX = x;
        lastBroadcastY = y;
        lastBroadcastZ = z;
        lastBroadcastYaw = yaw;
        lastBroadcastPitch = pitch;
        lastBroadcastHeadYaw = headYaw;
    }

    public int fuseTicks() { return explodeFuse; }
    public double homeX() { return homeX; }
    public double homeY() { return homeY; }
    public double homeZ() { return homeZ; }
    public boolean isProvoked() { return provoked; }
    public boolean isOnFire() { return onFire; }
    public ServerPlayer target() { return target; }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
