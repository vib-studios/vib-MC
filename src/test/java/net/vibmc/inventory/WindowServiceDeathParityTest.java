package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.GameMode;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Dead players must not keep or open container windows. */
class WindowServiceDeathParityTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player() {
        return new ServerPlayer(new World(41L, "window-death-test"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void deathReturnsCursorAndCraftingAndClearsOpenWindow() {
        ServerPlayer player = player();
        Inventory chest = new Inventory("Chest", 27);
        WindowSession session = new WindowSession(2, WindowSession.Type.CHEST, chest, null, 7L);
        WindowService.open(player, session);
        player.setCarriedItem(stack(ItemTypes.DIAMOND, 3));
        player.setWindowSlot(1, stack(ItemTypes.OAK_PLANKS, 2));

        player.kill();

        assertFalse(player.isAlive(), "kill() must mark the player dead");
        assertNull(player.getOpenWindow(), "dead player should not keep an open container");
        assertTrue(player.getCarriedItem().isEmpty(), "cursor must be returned on death");
        assertTrue(player.windowSlot(1).isEmpty(), "2x2 crafting grid must be cleared on death");
        assertEquals(3, player.getInventory().countItem(ItemTypes.DIAMOND));
        assertEquals(2, player.getInventory().countItem(ItemTypes.OAK_PLANKS));
    }

    @Test
    void deadPlayerCannotOpenContainerWindow() {
        ServerPlayer player = player();
        player.kill();
        Inventory chest = new Inventory("Chest", 27);
        WindowSession session = new WindowSession(2, WindowSession.Type.CHEST, chest, null, 8L);

        WindowService.open(player, session);

        assertNull(player.getOpenWindow(), "dead players must not open container windows");
    }

    @Test
    void spectatorCannotOpenContainerWindow() {
        ServerPlayer player = player();
        player.setGameMode(GameMode.SPECTATOR);
        Inventory chest = new Inventory("Chest", 27);
        WindowSession session = new WindowSession(2, WindowSession.Type.CHEST, chest, null, 9L);

        WindowService.open(player, session);

        assertNull(player.getOpenWindow(), "spectators must not open container windows");
    }
}
