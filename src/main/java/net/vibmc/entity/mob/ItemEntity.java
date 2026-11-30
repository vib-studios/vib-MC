package net.vibmc.entity.mob;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;

import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerDestroyEntities;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityRelativeMove;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSpawnEntity;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Effects;
import net.vibmc.world.World;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** A real dropped item entity: clients see it on the ground and pick it up by walking over it. */
public final class ItemEntity extends Entity {
    private static final double VIEW_RADIUS_SQ = 48.0 * 48.0;
    private static final int PICKUP_DELAY = 10;
    private static final int MAX_LIFETIME = 6000;

    private ItemStack stack;
    private final UUID owner;
    private final Set<UUID> viewers = new HashSet<>();
    private Vector3d velocity;
    private int age;
    private double lastBroadcastX, lastBroadcastY, lastBroadcastZ;

    public ItemEntity(World world, ItemStack stack, double x, double y, double z, UUID owner) {
        super(world);
        this.stack = stack == null ? ItemStack.EMPTY : stack.copy();
        this.owner = owner;
        setPosition(x, y, z);
        setRotation(0.0f, 0.0f);
        double angle = Math.random() * Math.PI * 2;
        this.velocity = new Vector3d(Math.cos(angle) * 0.02, 0.08, Math.sin(angle) * 0.02);
        this.lastBroadcastX = x;
        this.lastBroadcastY = y;
        this.lastBroadcastZ = z;
    }

    public ItemStack stack() { return stack.copy(); }
    public UUID owner() { return owner; }
    public int age() { return age; }
    public void setVelocity(double x, double y, double z) { this.velocity = new Vector3d(x, y, z); }

    /** Restores the remaining lifetime of a drop loaded from entity storage. */
    public void restoreAge(int savedAge) {
        this.age = Math.max(0, Math.min(MAX_LIFETIME, savedAge));
    }

    /** Called after the item is added to the world so nearby players can see the drop. */
    public static void spawnToViewers(ItemEntity item) {
        item.updateVisibility();
    }

    /** Streams the item to nearby players and removes it from view once they walk away. */
    private void updateVisibility() {
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            boolean shouldSee = player.isInWorld() && player.getWorld() == world
                    && player.getUser() != null && distanceSq(player) <= VIEW_RADIUS_SQ;
            UUID id = player.getUuid();
            if (shouldSee && !viewers.contains(id)) {
                sendSpawn(player.getUser(), this);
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

    private static void sendSpawn(User user, ItemEntity item) {
        ClientVersion version = user.getClientVersion();
        // 1.12 uses data=1 to announce that the spawn carries velocity; modern versions ignore it.
        int data = version.isOlderThan(ClientVersion.V_1_19) ? 1 : 0;
        Vector3d position = new Vector3d(item.getX(), item.getY(), item.getZ());
        user.sendPacket(new WrapperPlayServerSpawnEntity(item.getEntityId(),
                Optional.of(item.getUuid()), EntityTypes.ITEM, position,
                item.getPitch(), item.getYaw(), item.getYaw(), data, Optional.of(item.velocity)));
        user.sendPacket(new WrapperPlayServerEntityMetadata(item.getEntityId(),
                item.metadata(version)));
    }

    @Override
    public void tick() {
        if (!alive || age++ > MAX_LIFETIME) {
            destroy();
            return;
        }
        if (!onGround) {
            velocity = new Vector3d(velocity.x, Math.max(-0.4, velocity.y - 0.04), velocity.z);
            double nx = x + velocity.x, ny = y + velocity.y, nz = z + velocity.z;
            int floorY = (int) Math.floor(ny);
            if (blocksMovement(world.getBlockAt((int) Math.floor(nx), floorY,
                    (int) Math.floor(nz)))) {
                ny = floorY + 1.0 + 0.1;
                velocity = new Vector3d(velocity.x, 0, velocity.z);
                onGround = true;
            }
            setPosition(nx, ny, nz);
        }

        updateVisibility();
        broadcastMovement();
        if (age < PICKUP_DELAY) return;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (!player.isAlive() || !player.isInWorld() || player.getWorld() != world) continue;
            double dx = player.getX() - x, dy = player.getY() + 0.8 - y, dz = player.getZ() - z;
            if (dx * dx + dy * dy + dz * dz > 2.25) continue;
            if (owner != null && age < 40 && !owner.equals(player.getUuid())) continue;
            ItemStack pickup = stack();
            int leftover = player.getInventory().addItem(pickup);
            if (leftover == pickup.getAmount()) continue;
            player.sendInventory();
            Effects.sound(world, x, y, z, Sounds.ENTITY_ITEM_PICKUP, SoundCategory.PLAYER,
                    0.4f, 1.0f);
            if (leftover > 0) {
                stack.setAmount(leftover);
                broadcastMetadata();
            } else {
                destroy();
                return;
            }
        }
    }

    private java.util.List<EntityData<?>> metadata(ClientVersion version) {
        return java.util.Collections.singletonList(new EntityData<>(itemStackIndex(version),
                EntityDataTypes.ITEMSTACK, net.vibmc.inventory.ClientItems.sanitize(stack, version)));
    }

    private void broadcastMetadata() {
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (!viewers.contains(player.getUuid()) || player.getUser() == null) continue;
            ClientVersion version = player.getUser().getClientVersion();
            player.getUser().sendPacket(new WrapperPlayServerEntityMetadata(getEntityId(), metadata(version)));
        }
    }

    /** Item entities extend Entity directly, so their stack index follows the base layout. */
    static int itemStackIndex(ClientVersion version) {
        if (version.isOlderThan(ClientVersion.V_1_14)) return 6;
        if (version.isOlderThan(ClientVersion.V_1_17)) return 7;
        return 8;
    }

    private void broadcastMovement() {
        double dx = x - lastBroadcastX, dy = y - lastBroadcastY, dz = z - lastBroadcastZ;
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) < 0.0001) return;
        final double fdx = dx, fdy = dy, fdz = dz;
        for (Entity entity : world.getEntities()) {
            if (!(entity instanceof ServerPlayer)) continue;
            ServerPlayer player = (ServerPlayer) entity;
            if (!viewers.contains(player.getUuid()) || player.getWorld() != world
                    || player.getUser() == null) continue;
            player.getUser().sendPacket(new WrapperPlayServerEntityRelativeMove(getEntityId(),
                    fdx, fdy, fdz, onGround));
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
