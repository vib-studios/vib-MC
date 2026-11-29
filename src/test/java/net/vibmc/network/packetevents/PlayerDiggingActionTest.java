package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import org.junit.jupiter.api.Assertions;

class PlayerDiggingActionTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player(World world, GameMode mode) {
        ServerPlayer p = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        p.setGameMode(mode);
        return p;
    }

    @Test
    void dropItemDropsOneAndKeepsRemainder() {
        World world = new World(901L, "dig-test");
        ServerPlayer player = player(world, GameMode.SURVIVAL);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIAMOND, 3));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM, 0, 0, 0);

        assertEquals(2, player.getInventory().getSlot(player.getHeldItemSlot()).getAmount());
        ItemEntity drop = world.getEntities().stream().filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e).findFirst().orElse(null);
        assertNotNull(drop);
        assertEquals(ItemTypes.DIAMOND, drop.stack().getType());
        assertEquals(1, drop.stack().getAmount());
    }

    @Test
    void dropItemStackDropsWholeStack() {
        World world = new World(902L, "dig-test");
        ServerPlayer player = player(world, GameMode.SURVIVAL);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIRT, 5));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM_STACK, 0, 0, 0);

        assertTrue(player.getInventory().getSlot(player.getHeldItemSlot()).isEmpty());
        ItemEntity drop = world.getEntities().stream().filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e).findFirst().orElse(null);
        assertNotNull(drop);
        assertEquals(5, drop.stack().getAmount());
    }

    @Test
    void swapOffhandSwapsMainAndOffhand() {
        World world = new World(903L, "dig-test");
        ServerPlayer player = player(world, GameMode.SURVIVAL);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIAMOND_SWORD, 1));
        player.setOffhandItem(stack(ItemTypes.SHIELD, 1));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.SWAP_ITEM_WITH_OFFHAND, 0, 0, 0);

        assertEquals(ItemTypes.SHIELD, player.getInventory().getSlot(player.getHeldItemSlot()).getType());
        assertEquals(ItemTypes.DIAMOND_SWORD, player.getOffhandItem().getType());
    }

    @Test
    void spectatorCannotDropOrSwap() {
        World world = new World(904L, "dig-test");
        ServerPlayer player = player(world, GameMode.SPECTATOR);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIAMOND, 2));
        player.setOffhandItem(stack(ItemTypes.SHIELD, 1));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM, 0, 0, 0);
        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.SWAP_ITEM_WITH_OFFHAND, 0, 0, 0);

        assertEquals(2, player.getInventory().getSlot(player.getHeldItemSlot()).getAmount());
        assertEquals(ItemTypes.SHIELD, player.getOffhandItem().getType());
        assertEquals(0, world.getEntities().stream().filter(e -> e instanceof ItemEntity).count());
    }
}
