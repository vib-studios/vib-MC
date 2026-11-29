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
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import net.vibmc.entity.Entity;
import org.junit.jupiter.api.Assertions;

/** Replacing an open window must preserve carried and 2x2 crafting contents. */
class WindowServiceOpenReplaceTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static int droppedAmount(ServerPlayer player, ItemType type) {
        int total = 0;
        for (Entity entity : player.getWorld().getEntities()) {
            if (!(entity instanceof ItemEntity)) continue;
            ItemStack stack = ((ItemEntity) entity).stack();
            if (stack.getType() == type) total += stack.getAmount();
        }
        return total;
    }

    private static ServerPlayer playerWithUser() {
        World world = new World(4L, "window-replace-test");
        RecordingUser user = new RecordingUser("Tester");
        return new ServerPlayer(world, user, "Tester", user.getUUID());
    }

    @Test
    void openReplacesWindowAndReturnsCarriedAndCraftingItems() {
        ServerPlayer player = playerWithUser();
        Inventory furnaceA = new Inventory("Furnace A", 3);
        Inventory furnaceB = new Inventory("Furnace B", 3);
        WindowSession first = new WindowSession(1, WindowSession.Type.FURNACE, furnaceA, null, 10L);
        WindowSession second = new WindowSession(2, WindowSession.Type.FURNACE, furnaceB, null, 20L);

        WindowService.open(player, first);
        player.setCarriedItem(stack(ItemTypes.DIAMOND, 3));
        player.setWindowSlot(1, stack(ItemTypes.OAK_PLANKS, 2)); // 2x2 crafting slot
        player.setWindowSlot(4, stack(ItemTypes.STICK, 1));

        WindowService.open(player, second);

        assertEquals(second, player.getOpenWindow(), "new window should be installed");
        assertTrue(player.getCarriedItem().isEmpty(), "carried item must not remain on cursor");
        assertTrue(player.windowSlot(1).isEmpty(), "2x2 crafting grid must be cleared");
        assertTrue(player.windowSlot(4).isEmpty(), "2x2 crafting grid must be cleared");
        assertEquals(3, player.getInventory().countItem(ItemTypes.DIAMOND),
                "carried item must be returned to inventory");
        assertEquals(2, player.getInventory().countItem(ItemTypes.OAK_PLANKS),
                "2x2 crafting contents must be returned to inventory");
        assertEquals(1, player.getInventory().countItem(ItemTypes.STICK),
                "2x2 crafting contents must be returned to inventory");
        assertEquals(0, droppedAmount(player, ItemTypes.DIAMOND));
        assertEquals(0, droppedAmount(player, ItemTypes.OAK_PLANKS));
        assertEquals(0, droppedAmount(player, ItemTypes.STICK));
    }

    @Test
    void openReplacesWindowAndDropsLeftoversWhenInventoryFull() {
        ServerPlayer player = playerWithUser();
        for (int slot = 0; slot < 36; slot++) player.getInventory().setSlot(slot, stack(ItemTypes.DIRT, 64));
        Inventory furnaceA = new Inventory("Furnace A", 3);
        Inventory furnaceB = new Inventory("Furnace B", 3);
        WindowSession first = new WindowSession(1, WindowSession.Type.FURNACE, furnaceA, null, 11L);
        WindowSession second = new WindowSession(2, WindowSession.Type.FURNACE, furnaceB, null, 21L);

        WindowService.open(player, first);
        player.setCarriedItem(stack(ItemTypes.DIAMOND, 3));
        player.setWindowSlot(1, stack(ItemTypes.OAK_PLANKS, 2));

        WindowService.open(player, second);

        assertNotNull(player.getOpenWindow());
        assertTrue(player.getCarriedItem().isEmpty());
        assertTrue(player.windowSlot(1).isEmpty());
        assertEquals(0, player.getInventory().countItem(ItemTypes.DIAMOND));
        assertEquals(0, player.getInventory().countItem(ItemTypes.OAK_PLANKS));
        assertEquals(3, droppedAmount(player, ItemTypes.DIAMOND),
                "cursor item should drop if inventory cannot accept it");
        assertEquals(2, droppedAmount(player, ItemTypes.OAK_PLANKS),
                "crafting leftovers should drop if inventory cannot accept it");
    }

    private static final class RecordingUser extends User {
        private final List<PacketWrapper<?>> sent = new ArrayList<>();

        private RecordingUser(String name) {
            super(new EmbeddedChannel(), ConnectionState.PLAY, ClientVersion.V_1_12_2,
                    new UserProfile(UUID.randomUUID(), name));
        }

        @Override
        public void sendPacket(PacketWrapper<?> wrapper) {
            sent.add(wrapper);
        }
    }
}
