package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Assertions;

class CreativeInventoryActionTest {
    private static ItemStack stack(int amount) {
        return ItemStack.builder().type(ItemTypes.DIAMOND).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer creativePlayer(World world) {
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setGameMode(GameMode.CREATIVE);
        return player;
    }

    @Test
    void slot10UpdatesMainInventory() {
        World world = new World(1L, "creative-test");
        ServerPlayer player = creativePlayer(world);

        VibGameplayPacketListener.handleCreativeInventoryAction(player, 10, stack(3));

        assertEquals(ItemTypes.DIAMOND, player.windowSlot(10).getType());
        assertEquals(3, player.windowSlot(10).getAmount());
        assertEquals(3, player.getInventory().getSlot(10).getAmount());
    }

    @Test
    void slot5UpdatesArmor() {
        World world = new World(2L, "creative-test");
        ServerPlayer player = creativePlayer(world);
        ItemStack helmet = ItemStack.builder().type(ItemTypes.DIAMOND_HELMET).amount(1).version(ClientVersion.V_1_12_2).build();

        VibGameplayPacketListener.handleCreativeInventoryAction(player, 5, helmet);

        assertEquals(ItemTypes.DIAMOND_HELMET, player.windowSlot(5).getType());
        assertEquals(ItemTypes.DIAMOND_HELMET, player.getArmorPiece(0).getType());
    }

    @Test
    void slot45UpdatesOffhand() {
        World world = new World(3L, "creative-test");
        ServerPlayer player = creativePlayer(world);

        VibGameplayPacketListener.handleCreativeInventoryAction(player, 45, stack(7));

        assertEquals(ItemTypes.DIAMOND, player.windowSlot(45).getType());
        assertEquals(7, player.windowSlot(45).getAmount());
    }

    @Test
    void slotMinusOneDropsItem() {
        World world = new World(4L, "creative-test");
        ServerPlayer player = creativePlayer(world);

        VibGameplayPacketListener.handleCreativeInventoryAction(player, -1, stack(2));

        long drops = world.getEntities().stream().filter(e -> e instanceof ItemEntity).count();
        assertEquals(1, drops, "creative drop should spawn an item entity");
        ItemEntity item = world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e)
                .findFirst()
                .orElseThrow(AssertionError::new);
        assertEquals(ItemTypes.DIAMOND, item.stack().getType());
        assertEquals(2, item.stack().getAmount());
    }

    @Test
    void invalidSlotsAreRejectedAndResyncStateUnaffected() {
        World world = new World(5L, "creative-test");
        ServerPlayer player = creativePlayer(world);
        player.getInventory().setSlot(0, stack(5));

        VibGameplayPacketListener.handleCreativeInventoryAction(player, 0, stack(1)); // crafting result, read-only
        VibGameplayPacketListener.handleCreativeInventoryAction(player, 46, stack(1)); // out of range
        VibGameplayPacketListener.handleCreativeInventoryAction(player, 999, stack(1));

        assertTrue(player.windowSlot(0).isEmpty(), "slot 0 must remain result/read-only");
        assertEquals(5, player.getInventory().getSlot(0).getAmount(), "existing inventory unchanged");
        assertEquals(0, world.getEntities().stream().filter(e -> e instanceof ItemEntity).count());
    }

    @Test
    void nonCreativeActionIsIgnored() {
        World world = new World(6L, "creative-test");
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setGameMode(GameMode.SURVIVAL);

        VibGameplayPacketListener.handleCreativeInventoryAction(player, 10, stack(1));

        assertTrue(player.windowSlot(10).isEmpty());
    }
}
