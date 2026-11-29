package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockDropsTest {
    private static ItemStack tool(ItemType type) {
        return ItemStack.builder().type(type).amount(1).build();
    }

    private static ItemStack drop(WrappedBlockState block, ItemStack held, ClientVersion version) {
        return BlockDrops.drop(block, held, version, new Random(1L));
    }

    @Test
    void goldOreDropsRawGoldOnModernClients() {
        for (ClientVersion version : Arrays.asList(ClientVersion.V_1_17, ClientVersion.getLatest())) {
            ItemStack drop = drop(Blocks.state("gold_ore"), tool(ItemTypes.IRON_PICKAXE), version);
            assertFalse(drop.isEmpty(), "gold ore should yield a drop for " + version);
            assertEquals(ItemTypes.RAW_GOLD, drop.getType());
        }
    }

    @Test
    void goldOreDropsOreBlockOnLegacyClients() {
        ItemStack drop = drop(Blocks.state("gold_ore"), tool(ItemTypes.IRON_PICKAXE), ClientVersion.V_1_12_2);
        assertFalse(drop.isEmpty());
        assertEquals(ItemTypes.GOLD_ORE, drop.getType());
    }

    @Test
    void deepslateDiamondOreRequiresIronPickaxeAndDropsDiamond() {
        assertFalse(BlockDrops.canHarvest(Blocks.state("deepslate_diamond_ore"), null));
        assertFalse(BlockDrops.canHarvest(Blocks.state("deepslate_diamond_ore"), tool(ItemTypes.STONE_PICKAXE)));
        assertEquals(BlockDrops.Tier.IRON, BlockDrops.requiredTier(Blocks.state("deepslate_diamond_ore")));
        assertTrue(BlockDrops.canHarvest(Blocks.state("deepslate_diamond_ore"), tool(ItemTypes.IRON_PICKAXE)));
        assertEquals(ItemTypes.DIAMOND,
                drop(Blocks.state("deepslate_diamond_ore"), tool(ItemTypes.IRON_PICKAXE), ClientVersion.getLatest()).getType());
    }

    @Test
    void deepslateMetalOresDropRawMetalsOnModernClients() {
        for (ClientVersion version : Arrays.asList(ClientVersion.V_1_17, ClientVersion.getLatest())) {
            assertEquals(ItemTypes.RAW_GOLD,
                    drop(Blocks.state("deepslate_gold_ore"), tool(ItemTypes.IRON_PICKAXE), version).getType());
            assertEquals(ItemTypes.RAW_IRON,
                    drop(Blocks.state("deepslate_iron_ore"), tool(ItemTypes.STONE_PICKAXE), version).getType());
        }
    }

    @Test
    void deepslateMetalOresKeepLegacyOreDropsAndTiers() {
        assertFalse(BlockDrops.canHarvest(Blocks.state("deepslate_gold_ore"), tool(ItemTypes.STONE_PICKAXE)));
        assertTrue(BlockDrops.canHarvest(Blocks.state("deepslate_iron_ore"), tool(ItemTypes.STONE_PICKAXE)));
        assertEquals(ItemTypes.GOLD_ORE,
                drop(Blocks.state("deepslate_gold_ore"), tool(ItemTypes.IRON_PICKAXE), ClientVersion.V_1_12_2).getType());
        assertEquals(ItemTypes.IRON_ORE,
                drop(Blocks.state("deepslate_iron_ore"), tool(ItemTypes.STONE_PICKAXE), ClientVersion.V_1_12_2).getType());
    }

    @Test
    void deepslateGemAndRedstoneOresMatchStoneCounterparts() {
        assertEquals(ItemTypes.COAL, drop(Blocks.state("deepslate_coal_ore"),
                tool(ItemTypes.WOODEN_PICKAXE), ClientVersion.getLatest()).getType());
        assertEquals(ItemTypes.EMERALD,
                drop(Blocks.state("deepslate_emerald_ore"), tool(ItemTypes.IRON_PICKAXE), ClientVersion.getLatest()).getType());
        assertEquals(ItemTypes.LAPIS_LAZULI,
                drop(Blocks.state("deepslate_lapis_ore"), tool(ItemTypes.STONE_PICKAXE), ClientVersion.getLatest()).getType());
        ItemStack redstone = drop(Blocks.state("deepslate_redstone_ore"), tool(ItemTypes.IRON_PICKAXE), ClientVersion.getLatest());
        assertEquals(ItemTypes.REDSTONE, redstone.getType());
        assertTrue(redstone.getAmount() >= 4 && redstone.getAmount() <= 5,
                "deepslate redstone ore should use the stone ore amount range");
    }

    @Test
    void nonOakLeavesDropNothingByDefault() {
        for (WrappedBlockState leaves : Arrays.asList(Blocks.state("spruce_leaves"), Blocks.state("birch_leaves"),
                Blocks.state("jungle_leaves"), Blocks.state("acacia_leaves"))) {
            assertTrue(BlockDrops.destroyDrop(leaves, new Random(1L)).isEmpty(),
                    leaves.getType() + " should not drop itself");
        }
    }

    @Test
    void darkOakLeavesCanDropApplesLikeOakLeaves() {
        assertEquals(ItemTypes.APPLE, dropWithApple(Blocks.state("oak_leaves")).getType());
        assertEquals(ItemTypes.APPLE, dropWithApple(Blocks.state("dark_oak_leaves")).getType());
    }

    private static ItemStack dropWithApple(WrappedBlockState leaves) {
        for (long seed = 0; seed < 200; seed++) {
            ItemStack drop = BlockDrops.destroyDrop(leaves, new Random(seed));
            if (drop.getType() == ItemTypes.APPLE) return drop;
        }
        return ItemStack.EMPTY;
    }
}
