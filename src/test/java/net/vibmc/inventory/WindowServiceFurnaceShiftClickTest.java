package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow.WindowClickType;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Furnace;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shift-clicking into a furnace must try input, then fuel, and respect stack limits. */
class WindowServiceFurnaceShiftClickTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer playerWithFurnace(Inventory container) {
        ServerPlayer player = new ServerPlayer(new World(7L, "furnace-shift-click-test"), null,
                "Tester", UUID.randomUUID());
        player.setOpenWindow(new WindowSession(7, WindowSession.Type.FURNACE, container, null,
                WindowSession.NO_BLOCK_POSITION));
        return player;
    }

    @Test
    void shiftClickFillsInputThenFuelWithTheRemainder() {
        Inventory container = new Inventory("Furnace", 3);
        container.setSlot(Furnace.INPUT, stack(ItemTypes.OAK_LOG, 63));
        ServerPlayer player = playerWithFurnace(container);
        player.getInventory().setSlot(9, stack(ItemTypes.OAK_LOG, 4));

        // With a 3-slot menu, main-inventory slot 9 is window slot 3.
        WindowService.click(player, 7, 3, 0, WindowClickType.QUICK_MOVE);

        assertEquals(64, container.getSlot(Furnace.INPUT).getAmount(), "the input fills first");
        assertEquals(3, container.getSlot(Furnace.FUEL).getAmount(), "the leftover is burnable, so it goes to fuel");
        assertTrue(player.getInventory().getSlot(9).isEmpty(), "no logs are left in the player inventory");
    }

    @Test
    void shiftClickNeverOverstacksAFurnaceSlot() {
        Inventory container = new Inventory("Furnace", 3);
        ServerPlayer player = playerWithFurnace(container);
        player.getInventory().setSlot(9, stack(ItemTypes.OAK_LOG, 70));

        WindowService.click(player, 7, 3, 0, WindowClickType.QUICK_MOVE);

        assertEquals(64, container.getSlot(Furnace.INPUT).getAmount(), "the input stops at one stack");
        assertEquals(6, container.getSlot(Furnace.FUEL).getAmount(), "the excess goes to the fuel slot");
        assertTrue(player.getInventory().getSlot(9).isEmpty());
    }
}
