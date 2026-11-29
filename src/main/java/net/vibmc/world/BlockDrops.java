package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.vibmc.entity.mob.ItemEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * What a broken block yields, and which tool is required to yield anything.
 *
 * Player mining honours tool tiers. Blocks destroyed by an explosion, decay, or a block update
 * ignore tiers and drop as visible item entities so no destruction silently eats the loot.
 * Stone yields cobblestone and ore drops follow modern semantics: iron ore yields raw iron for
 * 1.17+ clients, while older clients receive the ore block instead (see {@code ClientItems}).
 */
public final class BlockDrops {
    /** Mining tiers, ordered. A block is only harvestable by a tool at or above its tier. */
    public enum Tier { NONE, WOOD, STONE, IRON, DIAMOND }

    private static final Map<StateType, ItemType> DROPS = new HashMap<>();
    private static final Map<StateType, int[]> DROP_AMOUNTS = new HashMap<>();
    private static final Map<StateType, Tier> PICKAXE_TIERS = new HashMap<>();
    private static final Map<ItemType, Tier> PICKAXE_LEVELS = new HashMap<>();
    private static final Random DROP_RANDOM = new Random();

    static {
        // Blocks whose drop differs from the block itself.
        DROPS.put(StateTypes.STONE, ItemTypes.COBBLESTONE);
        DROPS.put(StateTypes.GRASS_BLOCK, ItemTypes.DIRT);
        DROPS.put(StateTypes.COAL_ORE, ItemTypes.COAL);
        DROPS.put(StateTypes.DIAMOND_ORE, ItemTypes.DIAMOND);
        DROPS.put(StateTypes.EMERALD_ORE, ItemTypes.EMERALD);
        DROPS.put(StateTypes.REDSTONE_ORE, ItemTypes.REDSTONE);
        DROPS.put(StateTypes.LAPIS_ORE, ItemTypes.LAPIS_LAZULI);
        DROPS.put(StateTypes.DEEPSLATE_COAL_ORE, ItemTypes.COAL);
        DROPS.put(StateTypes.DEEPSLATE_DIAMOND_ORE, ItemTypes.DIAMOND);
        DROPS.put(StateTypes.DEEPSLATE_EMERALD_ORE, ItemTypes.EMERALD);
        DROPS.put(StateTypes.DEEPSLATE_REDSTONE_ORE, ItemTypes.REDSTONE);
        DROPS.put(StateTypes.DEEPSLATE_LAPIS_ORE, ItemTypes.LAPIS_LAZULI);
        DROPS.put(StateTypes.OAK_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.SPRUCE_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.BIRCH_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.JUNGLE_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.ACACIA_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.DARK_OAK_LEAVES, ItemTypes.AIR);
        DROPS.put(StateTypes.FIRE, ItemTypes.AIR);
        DROPS.put(StateTypes.NETHER_PORTAL, ItemTypes.AIR);
        DROPS.put(StateTypes.END_PORTAL, ItemTypes.AIR);
        DROPS.put(StateTypes.GLASS, ItemTypes.AIR);
        DROPS.put(StateTypes.DEAD_BUSH, ItemTypes.AIR);

        // Multi-item drops as {minimum, maximum}.
        DROP_AMOUNTS.put(StateTypes.REDSTONE_ORE, new int[]{4, 5});
        DROP_AMOUNTS.put(StateTypes.LAPIS_ORE, new int[]{4, 8});
        DROP_AMOUNTS.put(StateTypes.DEEPSLATE_REDSTONE_ORE, new int[]{4, 5});
        DROP_AMOUNTS.put(StateTypes.DEEPSLATE_LAPIS_ORE, new int[]{4, 8});

        // Tool requirements. Anything absent drops without a tool.
        PICKAXE_TIERS.put(StateTypes.STONE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.COBBLESTONE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.ANDESITE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.DIORITE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.COAL_ORE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.FURNACE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.IRON_ORE, Tier.STONE);
        PICKAXE_TIERS.put(StateTypes.LAPIS_ORE, Tier.STONE);
        PICKAXE_TIERS.put(StateTypes.GOLD_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.DIAMOND_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.EMERALD_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.REDSTONE_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_COAL_ORE, Tier.WOOD);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_IRON_ORE, Tier.STONE);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_LAPIS_ORE, Tier.STONE);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_GOLD_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_DIAMOND_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_EMERALD_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.DEEPSLATE_REDSTONE_ORE, Tier.IRON);
        PICKAXE_TIERS.put(StateTypes.OBSIDIAN, Tier.DIAMOND);

        PICKAXE_LEVELS.put(ItemTypes.WOODEN_PICKAXE, Tier.WOOD);
        PICKAXE_LEVELS.put(ItemTypes.GOLDEN_PICKAXE, Tier.WOOD);
        PICKAXE_LEVELS.put(ItemTypes.STONE_PICKAXE, Tier.STONE);
        PICKAXE_LEVELS.put(ItemTypes.IRON_PICKAXE, Tier.IRON);
        PICKAXE_LEVELS.put(ItemTypes.DIAMOND_PICKAXE, Tier.DIAMOND);
    }

    private BlockDrops() {}

    /**
     * The item a block drops as itself. Block-state names are not namespaced while item names
     * are, so the qualified form has to be tried as well.
     */
    private static ItemType itemFor(StateType type) {
        String name = type.getName().toString();
        ItemType item = ItemTypes.getByName(name);
        if (item == null && name.indexOf(':') < 0) item = ItemTypes.getByName("minecraft:" + name);
        return item;
    }

    /** The tool tier required to get a drop out of this block. */
    public static Tier requiredTier(WrappedBlockState block) {
        Tier tier = PICKAXE_TIERS.get(block.getType());
        return tier == null ? Tier.NONE : tier;
    }

    /** The tier the held item provides. */
    public static Tier heldTier(ItemStack held) {
        if (held == null || held.isEmpty()) return Tier.NONE;
        Tier tier = PICKAXE_LEVELS.get(held.getType());
        return tier == null ? Tier.NONE : tier;
    }

    public static boolean canHarvest(WrappedBlockState block, ItemStack held) {
        return heldTier(held).ordinal() >= requiredTier(block).ordinal();
    }

    /** The stack a modern client earns by mining {@code block} with {@code held}. */
    public static ItemStack drop(WrappedBlockState block, ItemStack held, Random random) {
        return drop(block, held, ClientVersion.getLatest(), random);
    }

    /** The stack a specific client earns by mining {@code block} with {@code held}. */
    public static ItemStack drop(WrappedBlockState block, ItemStack held, ClientVersion version,
                                 Random random) {
        if (!canHarvest(block, held)) return ItemStack.EMPTY;
        return dropIgnoringTool(block, version, random);
    }

    /**
     * The stack a block yields when something other than a player destroys it. Explosions and
     * decay do not care about tool tiers, so stone still drops cobblestone without a pickaxe.
     */
    public static ItemStack destroyDrop(WrappedBlockState block, Random random) {
        return dropIgnoringTool(block, ClientVersion.getLatest(), random);
    }

    private static ItemStack dropIgnoringTool(WrappedBlockState block, ClientVersion version,
                                              Random random) {
        if (block == null || Blocks.same(block, Blocks.state("air")) || (block != null && block.isFluid())) return ItemStack.EMPTY;
        Random source = random != null ? random : DROP_RANDOM;
        // Leaves are the only food source in a world with no farming or mobs, so they drop
        // apples more generously than vanilla's 0.5%.
        if (block.getType() == StateTypes.OAK_LEAVES || block.getType() == StateTypes.DARK_OAK_LEAVES) {
            return source.nextInt(20) == 0
                    ? ItemStack.builder().type(ItemTypes.APPLE).amount(1)
                        .version(ClientVersion.V_1_12_2).build()
                    : ItemStack.EMPTY;
        }
        boolean modern = version != null && version.isNewerThanOrEquals(ClientVersion.V_1_17);
        ItemType type = DROPS.get(block.getType());
        if (type == null) type = itemFor(block.getType());
        if (block.getType() == StateTypes.IRON_ORE || block.getType() == StateTypes.DEEPSLATE_IRON_ORE) {
            type = modern ? ItemTypes.RAW_IRON : ItemTypes.IRON_ORE;
        } else if (block.getType() == StateTypes.GOLD_ORE || block.getType() == StateTypes.DEEPSLATE_GOLD_ORE) {
            type = modern ? ItemTypes.RAW_GOLD : ItemTypes.GOLD_ORE;
        }
        if (type == null || type == ItemTypes.AIR) return ItemStack.EMPTY;
        int amount = 1;
        int[] range = DROP_AMOUNTS.get(block.getType());
        if (range != null) amount = range[0] + source.nextInt(range[1] - range[0] + 1);
        // Gravel occasionally yields flint instead of itself, as in vanilla.
        if (Blocks.same(block, Blocks.state("gravel")) && source.nextInt(10) == 0) type = ItemTypes.FLINT;
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    /**
     * Spawns the block's drop as a real item entity. {@code held} is null when nothing player-like
     * destroyed the block, in which case tool tiers are ignored and anyone may collect the drop.
     */
    public static void spawnDrop(World world, int x, int y, int z, WrappedBlockState block,
                                 ItemStack held, UUID owner) {
        spawnDrop(world, x, y, z, block, held, ClientVersion.getLatest(), owner);
    }

    /** Spawns a drop tailored to the client that broke the block. */
    public static void spawnDrop(World world, int x, int y, int z, WrappedBlockState block,
                                 ItemStack held, ClientVersion version, UUID owner) {
        if (world == null) return;
        ItemStack drop = held == null ? destroyDrop(block, DROP_RANDOM)
                : drop(block, held, version, DROP_RANDOM);
        if (drop.isEmpty()) return;
        ItemEntity item = new ItemEntity(world, drop, x + 0.5, y + 0.5, z + 0.5, owner);
        world.addEntity(item);
        ItemEntity.spawnToViewers(item);
    }
}
