package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CreativeDropParityTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player(World world, GameMode mode) {
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setGameMode(mode);
        return player;
    }

    private static List<ItemEntity> drops(World world) {
        return world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e)
                .collect(Collectors.toList());
    }

    private static ItemEntity onlyDrop(World world) {
        List<ItemEntity> items = drops(world);
        assertEquals(1, items.size(), "exactly one item entity should spawn");
        ItemEntity drop = items.get(0);
        assertNotNull(drop.stack());
        return drop;
    }

    @Test
    void creativeDropItemSpawnsOneWithoutConsumingHeldStack() {
        World world = new World(911L, "creative-drop-test");
        ServerPlayer player = player(world, GameMode.CREATIVE);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIAMOND, 3));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM, 0, 0, 0);

        ItemEntity drop = onlyDrop(world);
        assertEquals(ItemTypes.DIAMOND, drop.stack().getType());
        assertEquals(1, drop.stack().getAmount());
        assertEquals(3, player.getInventory().getSlot(player.getHeldItemSlot()).getAmount());
    }

    @Test
    void creativeDropItemStackSpawnsCopyWithoutEmptyingHeldSlot() {
        World world = new World(912L, "creative-drop-test");
        ServerPlayer player = player(world, GameMode.CREATIVE);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIRT, 5));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM_STACK, 0, 0, 0);

        ItemEntity drop = onlyDrop(world);
        assertEquals(ItemTypes.DIRT, drop.stack().getType());
        assertEquals(5, drop.stack().getAmount());
        assertEquals(5, player.getInventory().getSlot(player.getHeldItemSlot()).getAmount());
    }

    @Test
    void survivalDropItemStillConsumesOne() {
        World world = new World(913L, "creative-drop-test");
        ServerPlayer player = player(world, GameMode.SURVIVAL);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIAMOND, 3));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM, 0, 0, 0);

        assertEquals(1, onlyDrop(world).stack().getAmount());
        assertEquals(2, player.getInventory().getSlot(player.getHeldItemSlot()).getAmount());
    }

    @Test
    void survivalDropItemStackStillEmptiesHeldSlot() {
        World world = new World(914L, "creative-drop-test");
        ServerPlayer player = player(world, GameMode.SURVIVAL);
        player.getInventory().setSlot(player.getHeldItemSlot(), stack(ItemTypes.DIRT, 5));

        VibGameplayPacketListener.handlePlayerDigging(player, DiggingAction.DROP_ITEM_STACK, 0, 0, 0);

        assertEquals(5, onlyDrop(world).stack().getAmount());
        assertTrue(player.getInventory().getSlot(player.getHeldItemSlot()).isEmpty());
    }
}
