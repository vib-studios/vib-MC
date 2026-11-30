package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow.WindowClickType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;
import net.vibmc.world.BlockEntities;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Shared container viewers must see each other's clicks, including at the legitimate packed
 * position 0L; windows without a backing block must not refresh unrelated viewers.
 */
class WindowServiceSharedRefreshTest {
    private VibMC previousServer;

    /** Force refreshSharedViewers to use the actors in this test's world, not a running server. */
    @BeforeEach
    void isolateServerSingleton() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        previousServer = (VibMC) instance.get(null);
        instance.set(null, null);
    }

    @AfterEach
    void restoreServerSingleton() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void chestAtOriginRefreshesOtherViewerAfterClick() {
        World world = new World(11L, "window-shared-refresh");
        long origin = BlockEntities.pack(0, 0, 0);
        assertEquals(0L, origin, "0L is a valid packed position, not an unbacked sentinel");
        assertNotEquals(WindowSession.NO_BLOCK_POSITION, origin);

        Inventory chest = world.blockEntities().container(0, 0, 0, "Chest", BlockEntities.CHEST_SIZE);
        RecordingUser actorUser = new RecordingUser("Actor");
        RecordingUser viewerUser = new RecordingUser("Viewer");
        ServerPlayer actor = player(world, actorUser, "Actor");
        ServerPlayer viewer = player(world, viewerUser, "Viewer");
        WindowSession actorWindow = new WindowSession(3, WindowSession.Type.CHEST, chest, null, origin);
        WindowSession viewerWindow = new WindowSession(4, WindowSession.Type.CHEST, chest, null, origin);
        WindowService.open(actor, actorWindow);
        WindowService.open(viewer, viewerWindow);
        actorUser.items.clear();
        viewerUser.items.clear();

        // In a chest window the 27 menu slots and 27 main slots come first: inventory slot 0 is 54.
        actor.getInventory().setSlot(0, stack(ItemTypes.DIRT, 4));
        WindowService.click(actor, 3, BlockEntities.CHEST_SIZE + 27, 0, WindowClickType.QUICK_MOVE);

        assertEquals(4, chest.countItem(ItemTypes.DIRT));
        assertTrue(actor.getInventory().getSlot(0).isEmpty());
        assertTrue(viewer.getInventory().getSlot(0).isEmpty(), "only the actor's inventory changes");

        WrapperPlayServerWindowItems actorItems = actorUser.lastWindowItems();
        WrapperPlayServerWindowItems viewerItems = viewerUser.lastWindowItems();
        assertEquals(3, actorItems.getWindowId());
        assertEquals(4, viewerItems.getWindowId(), "each viewer keeps its own window id");
        assertTrue(actorItems.getStateId() > 0);
        assertTrue(viewerItems.getStateId() > 0);
        assertEquals(ItemTypes.DIRT, actorItems.getItems().get(0).getType());
        assertEquals(ItemTypes.DIRT, viewerItems.getItems().get(0).getType(),
                "the other viewer sees the clicked container slot");
        assertTrue(viewerItems.getCarriedItem().orElse(ItemStack.EMPTY).isEmpty(),
                "the other viewer keeps its own empty cursor");
    }

    @Test
    void nonBlockBackedWindowsDoNotRefreshOtherViewers() {
        World world = new World(12L, "window-shared-refresh-sentinel");
        long sentinel = WindowSession.NO_BLOCK_POSITION;
        Inventory actorChest = new Inventory("Actor chest", BlockEntities.CHEST_SIZE);
        Inventory viewerChest = new Inventory("Viewer chest", BlockEntities.CHEST_SIZE);
        RecordingUser actorUser = new RecordingUser("Actor");
        RecordingUser viewerUser = new RecordingUser("Viewer");
        ServerPlayer actor = player(world, actorUser, "Actor");
        ServerPlayer viewer = player(world, viewerUser, "Viewer");
        WindowService.open(actor, new WindowSession(3, WindowSession.Type.CHEST, actorChest, null, sentinel));
        WindowService.open(viewer, new WindowSession(4, WindowSession.Type.CHEST, viewerChest, null, sentinel));
        actorUser.items.clear();
        viewerUser.items.clear();

        actor.getInventory().setSlot(0, stack(ItemTypes.DIRT, 2));
        WindowService.click(actor, 3, BlockEntities.CHEST_SIZE + 27, 0, WindowClickType.QUICK_MOVE);

        assertEquals(2, actorChest.countItem(ItemTypes.DIRT));
        assertEquals(0, viewerChest.countItem(ItemTypes.DIRT));
        assertEquals(1, actorUser.items.size(), "actor still gets its own resync");
        assertTrue(viewerUser.items.isEmpty(), "unbacked windows must not cross-refresh viewers");
    }

    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    private static ServerPlayer player(World world, RecordingUser user, String name) {
        ServerPlayer player = new ServerPlayer(world, user, name, user.getProfile().getUUID());
        world.addEntity(player);
        return player;
    }

    private static final class RecordingUser extends User {
        private final List<WrapperPlayServerWindowItems> items = new ArrayList<>();

        private RecordingUser(String name) {
            super(new Object(), ConnectionState.PLAY, ClientVersion.V_1_12_2,
                    new UserProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        }

        @Override
        public void sendPacket(Object packet) {
            capture(packet);
        }

        @Override
        public void sendPacket(PacketWrapper<?> packet) {
            capture(packet);
        }

        @Override
        public void writePacket(Object packet) {
            capture(packet);
        }

        @Override
        public void writePacket(PacketWrapper<?> packet) {
            capture(packet);
        }

        private void capture(Object packet) {
            if (!(packet instanceof WrapperPlayServerWindowItems)) return;
            WrapperPlayServerWindowItems itemsPacket = (WrapperPlayServerWindowItems) packet;
            List<ItemStack> copy = new ArrayList<>();
            for (ItemStack item : itemsPacket.getItems()) copy.add(item == null ? null : item.copy());
            ItemStack carried = itemsPacket.getCarriedItem().orElse(null);
            items.add(new WrapperPlayServerWindowItems(itemsPacket.getWindowId(), itemsPacket.getStateId(),
                    copy, carried == null ? null : carried.copy()));
        }

        private WrapperPlayServerWindowItems lastWindowItems() {
            assertTrue(!items.isEmpty(), "expected a WindowItems packet");
            return items.get(items.size() - 1);
        }
    }
}
