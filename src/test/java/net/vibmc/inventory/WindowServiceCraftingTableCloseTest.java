package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import io.netty.channel.embedded.EmbeddedChannel;
import net.vibmc.crafting.CraftingGrid;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.BlockEntities;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** #1788: crafting table 3x3 grid contents must return to player on close/replace. */
class WindowServiceCraftingTableCloseTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer playerWithUser(String worldName) {
        World world = new World(99L, worldName);
        RecordingUser user = new RecordingUser("Tester");
        return new ServerPlayer(world, user, "Tester", user.getUUID());
    }

    @Test
    void closingCraftingTableReturns3x3Grid() {
        ServerPlayer player = playerWithUser("craft-close");
        CraftingGrid grid = player.getWorld().blockEntities().craftingTable(1, 64, 1);
        grid.setSlot(0, stack(ItemTypes.DIAMOND, 1));
        grid.setSlot(4, stack(ItemTypes.STICK, 2));
        WindowSession session = new WindowSession(5, WindowSession.Type.CRAFTING_TABLE, null, grid,
                BlockEntities.pack(1, 64, 1));
        WindowService.open(player, session);

        WindowService.close(player, false);

        assertNull(player.getOpenWindow());
        assertTrue(grid.getSlot(0).isEmpty(), "3x3 slot 0 should be cleared on close");
        assertTrue(grid.getSlot(4).isEmpty(), "3x3 slot 4 should be cleared on close");
        assertEquals(1, player.getInventory().countItem(ItemTypes.DIAMOND));
        assertEquals(2, player.getInventory().countItem(ItemTypes.STICK));
    }

    @Test
    void replacingCraftingTableReturns3x3Grid() {
        ServerPlayer player = playerWithUser("craft-replace");
        CraftingGrid grid = player.getWorld().blockEntities().craftingTable(1, 64, 1);
        grid.setSlot(0, stack(ItemTypes.DIAMOND, 1));
        grid.setSlot(8, stack(ItemTypes.OAK_PLANKS, 3));
        WindowSession first = new WindowSession(5, WindowSession.Type.CRAFTING_TABLE, null, grid,
                BlockEntities.pack(1, 64, 1));
        WindowService.open(player, first);

        Inventory chest = new Inventory("Chest", 27);
        WindowSession second = new WindowSession(6, WindowSession.Type.CHEST, chest, null, 99L);
        WindowService.open(player, second);

        assertEquals(second, player.getOpenWindow(), "replacement window should be installed");
        assertTrue(grid.getSlot(0).isEmpty(), "3x3 slot 0 should be cleared on replace");
        assertTrue(grid.getSlot(8).isEmpty(), "3x3 slot 8 should be cleared on replace");
        assertEquals(1, player.getInventory().countItem(ItemTypes.DIAMOND));
        assertEquals(3, player.getInventory().countItem(ItemTypes.OAK_PLANKS));
    }

    private static final class RecordingUser extends User {
        private RecordingUser(String name) {
            super(new EmbeddedChannel(), ConnectionState.PLAY, ClientVersion.V_1_12_2,
                    new UserProfile(UUID.randomUUID(), name));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            // no-op
        }
    }
}
