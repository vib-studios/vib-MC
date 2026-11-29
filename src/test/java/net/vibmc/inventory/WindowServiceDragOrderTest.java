package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow.WindowClickType;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Drag painting must distribute items in the order slots were painted. */
class WindowServiceDragOrderTest {
    private static final int HOTBAR_0 = 36; // inv 0
    private static final int HOTBAR_1 = 37; // inv 1
    private static final int HOTBAR_4 = 40; // inv 4; HashSet bucket order differs from insertion 0,4,1

    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player() {
        return new ServerPlayer(new World(43L, "window-drag-order-test"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void leftDragDistributesInInsertionOrder() {
        ServerPlayer player = player();
        // 5 items across 3 painted slots: algorithm yields [2,1,2] in insertion order.
        // Integer HashSet iteration for 36,40,37 differs from insertion (36,40,37), so
        // HashSet would misassign the 2nd/3rd shares.
        player.setCarriedItem(stack(ItemTypes.COBBLESTONE, 5));

        WindowService.click(player, 0, -999, 0, WindowClickType.QUICK_CRAFT); // start left drag
        WindowService.click(player, 0, HOTBAR_0, 1, WindowClickType.QUICK_CRAFT);
        WindowService.click(player, 0, HOTBAR_4, 1, WindowClickType.QUICK_CRAFT);
        WindowService.click(player, 0, HOTBAR_1, 1, WindowClickType.QUICK_CRAFT);
        WindowService.click(player, 0, -999, 2, WindowClickType.QUICK_CRAFT); // finish

        assertEquals(2, player.getInventory().getSlot(0).getAmount(), "first painted slot gets first share");
        assertEquals(1, player.getInventory().getSlot(4).getAmount(), "second painted slot gets second share");
        assertEquals(2, player.getInventory().getSlot(1).getAmount(), "third painted slot gets third share");
        assertTrue(player.getCarriedItem().isEmpty());
    }
}
