package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PickItemSlotParityTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player(long seed) {
        return new ServerPlayer(new World(seed, "pick-item-parity"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void mainInventorySlotUsesProtocolIndex() {
        ServerPlayer player = player(1L);
        player.getInventory().setSlot(20, stack(ItemTypes.STICK, 1));
        player.getInventory().setSlot(0, stack(ItemTypes.DIRT, 2));
        player.setHeldItemSlot(0);

        VibGameplayPacketListener.handlePickItem(player, 20);

        assertEquals(ItemTypes.STICK, player.getInventory().getSlot(1).getType(),
                "main-inventory slot 20 must be swapped into the first empty hotbar slot");
        assertEquals(ItemTypes.AIR, player.getInventory().getSlot(20).getType(),
                "source slot should become empty after swapping with empty hotbar slot");
        assertEquals(ItemTypes.DIRT, player.getInventory().getSlot(0).getType());
        assertEquals(1, player.getHeldItemSlot());
    }

    @Test
    void offhandSlotPicksOffhandInsteadOfHotbarFour() {
        ServerPlayer player = player(2L);
        for (int slot = 0; slot < 9; slot++) {
            if (slot != 4) player.getInventory().setSlot(slot, stack(ItemTypes.DIRT, 1));
        }
        player.setOffhandItem(stack(ItemTypes.SHIELD, 1));

        VibGameplayPacketListener.handlePickItem(player, 40);

        assertEquals(ItemTypes.SHIELD, player.getInventory().getSlot(4).getType(),
                "PICK_ITEM slot 40 must pick the off-hand item into the first empty hotbar slot");
        assertEquals(ItemTypes.AIR, player.getOffhandItem().getType(),
                "empty hotbar slot swapped into offhand");
        assertEquals(4, player.getHeldItemSlot());
    }

    @Test
    void windowOnlySlotNumbersAreIgnored() {
        ServerPlayer player = player(3L);
        player.getInventory().setSlot(0, stack(ItemTypes.DIRT, 2));
        player.setHeldItemSlot(3);

        for (int slot : new int[]{-1, 36, 39, 41, 45, 999}) {
            VibGameplayPacketListener.handlePickItem(player, slot);
            assertEquals(3, player.getHeldItemSlot(), "slot " + slot + " is not a pick-item inventory slot");
            assertEquals(ItemTypes.DIRT, player.getInventory().getSlot(0).getType());
        }
    }
}
