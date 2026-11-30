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

/** Double-click collect should gather partial stacks before full stacks, like vanilla. */
class WindowServicePickupAllParityTest {
    private static final int HOTBAR_0 = 36; // inv 0
    private static final int HOTBAR_1 = 37; // inv 1
    private static final int HOTBAR_2 = 38; // inv 2

    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player() {
        return new ServerPlayer(new World(47L, "window-pickup-all-test"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void pickupAllCollectsPartialStacksBeforeFullStacks() {
        ServerPlayer player = player();
        player.setCarriedItem(stack(ItemTypes.COBBLESTONE, 40));
        // Full stack before partial stack - vanilla should still take partial first.
        player.getInventory().setSlot(0, stack(ItemTypes.COBBLESTONE, 64));
        player.getInventory().setSlot(1, stack(ItemTypes.COBBLESTONE, 30));

        WindowService.click(player, 0, HOTBAR_0, 0, WindowClickType.PICKUP_ALL);

        assertEquals(64, player.getCarriedItem().getAmount(), "cursor should fill to max stack");
        assertEquals(64, player.getInventory().getSlot(0).getAmount(),
                "full stack should be left intact when partial stack can fill cursor");
        assertEquals(6, player.getInventory().getSlot(1).getAmount(),
                "partial stack should be consumed first");
    }

    @Test
    void pickupAllStillCollectsFullStacksWhenNeeded() {
        ServerPlayer player = player();
        player.setCarriedItem(stack(ItemTypes.COBBLESTONE, 5));
        player.getInventory().setSlot(0, stack(ItemTypes.COBBLESTONE, 64));
        player.getInventory().setSlot(1, stack(ItemTypes.COBBLESTONE, 32));
        player.getInventory().setSlot(2, stack(ItemTypes.COBBLESTONE, 64));

        WindowService.click(player, 0, HOTBAR_0, 0, WindowClickType.PICKUP_ALL);

        assertEquals(64, player.getCarriedItem().getAmount());
        assertTrue(player.getInventory().getSlot(1).isEmpty(), "partial stack consumed first");
        assertEquals(37, player.getInventory().getSlot(0).getAmount(),
                "remaining needed amount comes from full stacks in slot order");
        assertEquals(64, player.getInventory().getSlot(2).getAmount(),
                "later full stack untouched when cursor already full");
    }
}
