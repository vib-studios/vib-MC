package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.inventory.Weapons;
import net.vibmc.player.GameMode;
import net.vibmc.server.VibMC;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns every living mob in the server. Mobs are ticked by their world (through
 * {@link net.vibmc.entity.Entity}), but this manager owns discovery, spawning, caps, and the
 * bridge between player attacks and mob entities.
 */
public final class MobManager {
    private static final int SPAWN_CHECK_INTERVAL = 200;
    private static final int MIN_SPAWN_DISTANCE_SQ = 24 * 24;
    private static final int MAX_SPAWN_DISTANCE_SQ = 64 * 64;
    private static final int MAX_MOBS_PER_WORLD = 60;
    private static final int MAX_HOSTILE_PER_WORLD = 30;

    private static final int DRAGON_RESPAWN_DELAY = 2000;

    private final Map<Integer, Mob> mobs = new ConcurrentHashMap<>();
    private final Random random = new Random();
    private long tickCounter;
    private long dragonRespawnTick;
    private boolean dragonSpawned;

    /** Spawns a mob at an exact position and registers it for lookup and ticking. */
    public Mob spawn(World world, MobType type, double x, double y, double z) {
        if (world == null || type == null) return null;
        Mob mob = new Mob(world, type, x, y, z);
        mobs.put(mob.getEntityId(), mob);
        world.addEntity(mob);
        return mob;
    }

    /** Spawns a mob in the first air block above the highest solid block at the given column. */
    public Mob spawnAtSurface(World world, MobType type, int x, int z) {
        return spawn(world, type, x + 0.5, world.findSafeSpawnY(x, z), z + 0.5);
    }

    /**
     * Restores the mobs and item drops recorded in a world's {@code entities.dat}. Entities get
     * fresh runtime ids while keeping their saved type, position, health, and lifetime.
     */
    public int restoreEntities(World world) throws IOException {
        if (world == null) return 0;
        int restored = 0;
        for (Entity entity : world.storage().readEntities(world)) {
            world.addEntity(entity);
            if (entity instanceof Mob) {
                Mob mob = (Mob) entity;
                mobs.put(mob.getEntityId(), mob);
                if (mob.type() == MobType.ENDER_DRAGON) dragonSpawned = true;
            } else if (entity instanceof ItemEntity) {
                ItemEntity.spawnToViewers((ItemEntity) entity);
            }
            restored++;
        }
        return restored;
    }

    /** Handles a player attacking an entity id. Returns true when a mob was actually hit. */
    public boolean attack(ServerPlayer attacker, int entityId) {
        Mob mob = mobs.get(entityId);
        if (mob == null || !mob.isAlive() || mob.getWorld() != attacker.getWorld()) return false;
        double dx = mob.getX() - attacker.getX();
        double dy = mob.getY() - attacker.getY();
        double dz = mob.getZ() - attacker.getZ();
        if (dx * dx + dy * dy + dz * dz > 36.0) return false;
        net.vibmc.world.Effects.swing(attacker,
                com.github.retrooper.packetevents.protocol.player.InteractionHand.MAIN_HAND);
        float damage = Weapons.attackDamage(attacker.getInventory().getSlot(attacker.getHeldItemSlot()));
        if (!mob.hurt(damage, attacker)) return false;
        if (attacker.getGameModeEnum() != GameMode.CREATIVE) attacker.addExhaustion(0.1f);
        net.vibmc.world.Effects.sound(attacker.getWorld(), mob.getX(), mob.getY(), mob.getZ(),
                com.github.retrooper.packetevents.protocol.sound.Sounds.ENTITY_PLAYER_ATTACK_STRONG,
                com.github.retrooper.packetevents.protocol.sound.SoundCategory.PLAYER, 1.0f, 1.0f);
        return true;
    }

    /** Called once per server tick from the authoritative tick loop. */
    public void tick() {
        tickCounter++;
        boolean dragonAlive = false;
        for (Mob mob : mobs.values()) {
            if (mob.type() == MobType.ENDER_DRAGON && mob.isAlive()) dragonAlive = true;
        }
        if (dragonSpawned && !dragonAlive) {
            dragonSpawned = false;
            dragonRespawnTick = tickCounter + DRAGON_RESPAWN_DELAY;
        }
        mobs.values().removeIf(mob -> !mob.isAlive());
        VibMC server = VibMC.getInstance();
        if (server == null || tickCounter % SPAWN_CHECK_INTERVAL != 0) return;
        World end = server.getWorldManager().getEndWorld();
        if (end != null && tickCounter >= dragonRespawnTick && hasPlayerIn(end)
                && spawnEnderDragon(end) != null) {
            dragonSpawned = true;
        }
        for (World world : server.getWorldManager().getWorlds()) {
            tryNaturalSpawn(world);
        }
    }

    private boolean hasPlayerIn(World world) {
        for (Entity entity : world.getEntities()) {
            if (entity instanceof ServerPlayer && entity.getWorld() == world) return true;
        }
        return false;
    }

    private void tryNaturalSpawn(World world) {
        VibMC server = VibMC.getInstance();
        if (server == null) return;
        boolean monsters = server.getConfig().spawnMonsters();
        boolean animals = server.getConfig().spawnAnimals();
        if (!monsters && !animals) return;

        List<ServerPlayer> players = new ArrayList<>();
        for (Entity entity : world.getEntities()) {
            if (entity instanceof ServerPlayer && entity.getWorld() == world) {
                players.add((ServerPlayer) entity);
            }
        }
        if (players.isEmpty()) return;

        int hostileCount = 0;
        int total = 0;
        for (Mob mob : mobs.values()) {
            if (mob.getWorld() != world || !mob.isAlive()) continue;
            total++;
            if (mob.type().hostile()) hostileCount++;
        }
        if (total >= MAX_MOBS_PER_WORLD) return;

        ServerPlayer anchor = players.get(random.nextInt(players.size()));
        for (int attempt = 0; attempt < 8; attempt++) {
            int offsetX = 24 + random.nextInt(40);
            int offsetZ = 24 + random.nextInt(40);
            if (random.nextBoolean()) offsetX = -offsetX;
            if (random.nextBoolean()) offsetZ = -offsetZ;
            int x = (int) Math.floor(anchor.getX()) + offsetX;
            int z = (int) Math.floor(anchor.getZ()) + offsetZ;
            double dx = x - anchor.getX(), dz = z - anchor.getZ();
            int distSq = (int) (dx * dx + dz * dz);
            if (distSq < MIN_SPAWN_DISTANCE_SQ || distSq > MAX_SPAWN_DISTANCE_SQ) continue;

            MobType type = pickType(world, monsters, animals, hostileCount >= MAX_HOSTILE_PER_WORLD);
            if (type == null) continue;
            if (!isValidSpawn(world, type, x, z)) continue;
            spawnAtSurface(world, type, x, z);
            if (type.hostile()) hostileCount++;
            total++;
            if (total >= MAX_MOBS_PER_WORLD) return;
        }
    }

    private MobType pickType(World world, boolean monsters, boolean animals, boolean hostileCap) {
        List<MobType> candidates = new ArrayList<>();
        for (MobType type : MobType.values()) {
            if (type.habitat() != world.environment() || type == MobType.ENDER_DRAGON) continue;
            if (type.hostile()) {
                if (monsters && !hostileCap) candidates.add(type);
            } else if (animals) {
                candidates.add(type);
            }
        }
        if (candidates.isEmpty()) return null;
        return candidates.get(random.nextInt(candidates.size()));
    }

    private static boolean isValidSpawn(World world, MobType type, int x, int z) {
        int y = world.findSafeSpawnY(x, z);
        WrappedBlockState floor = world.getBlockAt(x, y - 1, z);
        if (floor == null || Blocks.same(floor, Blocks.AIR)
                || Blocks.same(floor, Blocks.LAVA) || Blocks.same(floor, Blocks.WATER)) return false;
        for (int offset = 0; offset < Mob.requiredHeadroom(type); offset++) {
            WrappedBlockState block = world.getBlockAt(x, y + offset, z);
            if (block == null || !Blocks.same(block, Blocks.AIR)) return false;
        }
        return true;
    }

    /** Spawns the Ender Dragon in the End, once, as the survival boss encounter. */
    public Mob spawnEnderDragon(World world) {
        if (world == null || world.environment() != WorldEnvironment.END) return null;
        for (Mob mob : mobs.values()) {
            if (mob.getWorld() == world && mob.type() == MobType.ENDER_DRAGON && mob.isAlive()) {
                return mob;
            }
        }
        int x = 0, z = 0;
        int y = world.findSafeSpawnY(x, z) + 12;
        Mob dragon = spawn(world, MobType.ENDER_DRAGON, x + 0.5, y, z + 0.5);
        if (dragon != null) dragonSpawned = true;
        return dragon;
    }

    public List<Mob> getMobs() {
        return Collections.unmodifiableList(new ArrayList<>(mobs.values()));
    }

    public Mob getByEntityId(int entityId) {
        return mobs.get(entityId);
    }

    public int size() { return mobs.size(); }
}
