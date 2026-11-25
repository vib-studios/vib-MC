package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.sound.Sound;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import net.vibmc.world.WorldEnvironment;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Definition of a mob that can live in the world. Values follow vanilla survival stats, with
 * movement and attack pacing tuned for this server's simple authority model so mobs cannot
 * outrun a walking player or land hits every few ticks.
 */
public enum MobType {
    // -- Overworld hostiles ---------------------------------------------------------------
    ZOMBIE(EntityTypes.ZOMBIE, "Zombie", 20, 0.14, 3.5, 2.5f, 20,
            Behavior.MELEE, WorldEnvironment.OVERWORLD, true, false,
            Sounds.ENTITY_ZOMBIE_AMBIENT, Sounds.ENTITY_ZOMBIE_HURT, Sounds.ENTITY_ZOMBIE_DEATH,
            drop(ItemTypes.ROTTEN_FLESH, 0, 1, 1.0f)),
    SKELETON(EntityTypes.SKELETON, "Skeleton", 20, 0.14, 16.0, 3.0f, 20,
            Behavior.RANGED, WorldEnvironment.OVERWORLD, true, false,
            Sounds.ENTITY_SKELETON_AMBIENT, Sounds.ENTITY_SKELETON_HURT, Sounds.ENTITY_SKELETON_DEATH,
            drop(ItemTypes.BONE, 0, 2, 1.0f), drop(ItemTypes.ARROW, 0, 2, 1.0f)),
    CREEPER(EntityTypes.CREEPER, "Creeper", 20, 0.16, 3.5, 0, 0,
            Behavior.EXPLOSIVE, WorldEnvironment.OVERWORLD, true, false,
            Sounds.ENTITY_CREEPER_PRIMED, Sounds.ENTITY_CREEPER_HURT, Sounds.ENTITY_CREEPER_DEATH,
            drop(ItemTypes.GUNPOWDER, 0, 2, 1.0f)),
    SPIDER(EntityTypes.SPIDER, "Spider", 16, 0.17, 3.5, 2.0f, 16,
            Behavior.MELEE, WorldEnvironment.OVERWORLD, true, false,
            Sounds.ENTITY_SPIDER_AMBIENT, Sounds.ENTITY_SPIDER_HURT, Sounds.ENTITY_SPIDER_DEATH,
            drop(ItemTypes.STRING, 0, 2, 1.0f), drop(ItemTypes.SPIDER_EYE, 0, 1, 0.33f)),
    ENDERMAN(EntityTypes.ENDERMAN, "Enderman", 40, 0.17, 16.0, 7.0f, 24,
            Behavior.TELEPORT, WorldEnvironment.OVERWORLD, true, false,
            Sounds.ENTITY_ENDERMAN_AMBIENT, Sounds.ENTITY_ENDERMAN_HURT, Sounds.ENTITY_ENDERMAN_DEATH,
            drop(ItemTypes.ENDER_PEARL, 0, 1, 1.0f)),

    // -- Nether hostiles ------------------------------------------------------------------
    BLAZE(EntityTypes.BLAZE, "Blaze", 20, 0.14, 16.0, 5.0f, 20,
            Behavior.RANGED, WorldEnvironment.NETHER, true, true,
            Sounds.ENTITY_BLAZE_AMBIENT, Sounds.ENTITY_BLAZE_HURT, Sounds.ENTITY_BLAZE_DEATH,
            drop(ItemTypes.BLAZE_ROD, 0, 1, 1.0f)),
    GHAST(EntityTypes.GHAST, "Ghast", 10, 0.15, 16.0, 4.0f, 40,
            Behavior.RANGED, WorldEnvironment.NETHER, true, true,
            Sounds.ENTITY_GHAST_AMBIENT, Sounds.ENTITY_GHAST_HURT, Sounds.ENTITY_GHAST_DEATH,
            drop(ItemTypes.GHAST_TEAR, 0, 1, 1.0f), drop(ItemTypes.GUNPOWDER, 0, 2, 1.0f)),
    MAGMA_CUBE(EntityTypes.MAGMA_CUBE, "Magma Cube", 16, 0.15, 3.5, 3.0f, 20,
            Behavior.MELEE, WorldEnvironment.NETHER, true, false,
            Sounds.ENTITY_MAGMA_CUBE_JUMP, Sounds.ENTITY_MAGMA_CUBE_HURT, Sounds.ENTITY_MAGMA_CUBE_DEATH,
            drop(ItemTypes.MAGMA_CREAM, 0, 1, 0.33f)),

    // -- The End --------------------------------------------------------------------------
    ENDER_DRAGON(EntityTypes.ENDER_DRAGON, "Ender Dragon", 200, 0.20, 32.0, 12.0f, 30,
            Behavior.DRAGON, WorldEnvironment.END, true, true,
            Sounds.ENTITY_ENDER_DRAGON_AMBIENT, Sounds.ENTITY_ENDER_DRAGON_HURT, Sounds.ENTITY_ENDER_DRAGON_DEATH,
            drop(ItemTypes.DRAGON_HEAD, 1, 1, 1.0f), drop(ItemTypes.ENDER_EYE, 1, 1, 1.0f)),

    // -- Passive survival animals ---------------------------------------------------------
    COW(EntityTypes.COW, "Cow", 20, 0.10, 3.5, 0, 0,
            Behavior.PASSIVE, WorldEnvironment.OVERWORLD, false, false,
            Sounds.ENTITY_COW_AMBIENT, Sounds.ENTITY_COW_HURT, Sounds.ENTITY_COW_DEATH,
            drop(ItemTypes.LEATHER, 0, 2, 1.0f), drop(ItemTypes.BEEF, 1, 3, 1.0f)),
    SHEEP(EntityTypes.SHEEP, "Sheep", 8, 0.10, 3.5, 0, 0,
            Behavior.PASSIVE, WorldEnvironment.OVERWORLD, false, false,
            Sounds.ENTITY_SHEEP_AMBIENT, Sounds.ENTITY_SHEEP_HURT, Sounds.ENTITY_SHEEP_DEATH,
            drop(ItemTypes.WHITE_WOOL, 1, 1, 1.0f), drop(ItemTypes.MUTTON, 1, 2, 1.0f)),
    PIG(EntityTypes.PIG, "Pig", 10, 0.10, 3.5, 0, 0,
            Behavior.PASSIVE, WorldEnvironment.OVERWORLD, false, false,
            Sounds.ENTITY_PIG_AMBIENT, Sounds.ENTITY_PIG_HURT, Sounds.ENTITY_PIG_DEATH,
            drop(ItemTypes.PORKCHOP, 1, 3, 1.0f)),
    CHICKEN(EntityTypes.CHICKEN, "Chicken", 4, 0.10, 3.5, 0, 0,
            Behavior.PASSIVE, WorldEnvironment.OVERWORLD, false, false,
            Sounds.ENTITY_CHICKEN_AMBIENT, Sounds.ENTITY_CHICKEN_HURT, Sounds.ENTITY_CHICKEN_DEATH,
            drop(ItemTypes.FEATHER, 0, 2, 1.0f), drop(ItemTypes.CHICKEN, 1, 1, 1.0f)),
    ;

    /** What the mob does when it notices a player. */
    public enum Behavior {
        PASSIVE, MELEE, RANGED, EXPLOSIVE, TELEPORT, DRAGON
    }

    /** A possible drop; {@code min} and {@code max} are inclusive item counts. */
    public static final class Drop {
        private final ItemType item;
        private final int min;
        private final int max;
        private final float chance;

        private Drop(ItemType item, int min, int max, float chance) {
            this.item = item;
            this.min = min;
            this.max = max;
            this.chance = chance;
        }

        public ItemType item() { return item; }
        public int min() { return min; }
        public int max() { return max; }
        public float chance() { return chance; }
    }

    private static Drop drop(ItemType item, int min, int max, float chance) {
        return new Drop(item, min, max, chance);
    }

    private final EntityType entityType;
    private final String displayName;
    private final float maxHealth;
    private final double moveSpeed;
    private final double followRange;
    private final float attackDamage;
    private final int attackInterval;
    private final Behavior behavior;
    private final WorldEnvironment habitat;
    private final boolean hostile;
    private final boolean flying;
    private final Sound ambientSound;
    private final Sound hurtSound;
    private final Sound deathSound;
    private final List<Drop> drops;

    MobType(EntityType entityType, String displayName, float maxHealth, double moveSpeed,
            double followRange, float attackDamage, int attackInterval, Behavior behavior,
            WorldEnvironment habitat, boolean hostile, boolean flying,
            Sound ambientSound, Sound hurtSound, Sound deathSound, Drop... drops) {
        this.entityType = entityType;
        this.displayName = displayName;
        this.maxHealth = maxHealth;
        this.moveSpeed = moveSpeed;
        this.followRange = followRange;
        this.attackDamage = attackDamage;
        this.attackInterval = attackInterval;
        this.behavior = behavior;
        this.habitat = habitat;
        this.hostile = hostile;
        this.flying = flying;
        this.ambientSound = ambientSound;
        this.hurtSound = hurtSound;
        this.deathSound = deathSound;
        this.drops = Collections.unmodifiableList(Arrays.asList(drops));
    }

    public EntityType entityType() { return entityType; }
    public String displayName() { return displayName; }
    public float maxHealth() { return maxHealth; }
    /** Horizontal blocks per tick. Deliberately slower than a walking player. */
    public double moveSpeed() { return moveSpeed; }
    public double followRange() { return followRange; }
    public float attackDamage() { return attackDamage; }
    /** Minimum ticks between attacks, including blocked hits. */
    public int attackInterval() { return attackInterval; }
    public Behavior behavior() { return behavior; }
    public WorldEnvironment habitat() { return habitat; }
    public boolean hostile() { return hostile; }
    public boolean flying() { return flying; }
    public Sound ambientSound() { return ambientSound; }
    public Sound hurtSound() { return hurtSound; }
    public Sound deathSound() { return deathSound; }
    public List<Drop> drops() { return drops; }

    /** Item shown in the mob's main hand, sent as an equipment packet when it spawns. */
    public ItemType mainHandItem() {
        return this == SKELETON ? ItemTypes.BOW : null;
    }

    public static MobType byName(String name) {
        if (name == null) return null;
        String normalized = name.toLowerCase(java.util.Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
        for (MobType type : values()) {
            String typeName = type.name().toLowerCase(java.util.Locale.ROOT).replace("_", "");
            if (typeName.equals(normalized) || type.displayName().toLowerCase(java.util.Locale.ROOT)
                    .replace(" ", "").equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
