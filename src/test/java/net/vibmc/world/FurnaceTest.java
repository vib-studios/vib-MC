package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.inventory.WindowSession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import org.junit.jupiter.api.Assertions;

class FurnaceTest {
    private static ItemStack stack(ItemType type, int amount) {
        return ItemStack.builder().type(type).amount(amount).version(ClientVersion.V_1_12_2).build();
    }

    @Test
    void sharedFurnaceViewersReceiveSlotRefreshWhenFuelConsumed() {
        World world = new World(7L, "furnace-shared");
        Furnace furnace = world.blockEntities().furnace(1, 64, 2);
        long pos = BlockEntities.pack(1, 64, 2);
        furnace.slots().setSlot(Furnace.INPUT, stack(ItemTypes.IRON_ORE, 1));
        furnace.slots().setSlot(Furnace.FUEL, stack(ItemTypes.COAL, 1));

        RecordingUser userA = new RecordingUser("A");
        RecordingUser userB = new RecordingUser("B");
        ServerPlayer playerA = player(world, userA, "A");
        ServerPlayer playerB = player(world, userB, "B");
        playerA.setOpenWindow(new WindowSession(3, WindowSession.Type.FURNACE, furnace.slots(), null, pos));
        playerB.setOpenWindow(new WindowSession(4, WindowSession.Type.FURNACE, furnace.slots(), null, pos));

        world.blockEntities().tick(world);

        assertTrue(furnace.burnTime() > 0, "fuel should be consumed");
        assertTrue(furnace.slots().getSlot(Furnace.FUEL).isEmpty(), "fuel should be consumed from slot");
        assertFalse(userA.windowItems.isEmpty(), "active viewer should receive window refresh");
        assertFalse(userB.windowItems.isEmpty(), "shared viewer should receive window refresh");

        WrapperPlayServerWindowItems packetA = userA.lastWindowItems();
        WrapperPlayServerWindowItems packetB = userB.lastWindowItems();
        assertEquals(3, packetA.getWindowId());
        assertEquals(4, packetB.getWindowId());
        assertTrue(packetA.getItems().get(Furnace.FUEL).isEmpty(), "viewer A sees consumed fuel");
        assertTrue(packetB.getItems().get(Furnace.FUEL).isEmpty(), "viewer B sees consumed fuel");
        assertEquals(ItemTypes.IRON_ORE, packetA.getItems().get(Furnace.INPUT).getType());
        assertEquals(ItemTypes.IRON_ORE, packetB.getItems().get(Furnace.INPUT).getType());
    }

    @Test
    void lavaBucketFuelLeavesEmptyBucketInFuelSlot() {
        World world = new World(7L, "furnace-lava-bucket");
        Furnace furnace = world.blockEntities().furnace(1, 64, 2);
        furnace.slots().setSlot(Furnace.INPUT, stack(ItemTypes.COBBLESTONE, 1));
        furnace.slots().setSlot(Furnace.FUEL, stack(ItemTypes.LAVA_BUCKET, 1));

        world.blockEntities().tick(world);

        assertTrue(furnace.burnTime() > 0, "lava bucket should be consumed as fuel");
        assertEquals(ItemTypes.BUCKET, furnace.slots().getSlot(Furnace.FUEL).getType(),
                "lava bucket fuel should leave an empty bucket");
        assertEquals(1, furnace.slots().getSlot(Furnace.FUEL).getAmount());
    }

    @Test
    void litFurnaceResetsCookProgressImmediatelyWhenItCannotCook() {
        World world = new World(7L, "furnace-lit-reset");
        Furnace furnace = world.blockEntities().furnace(1, 64, 2);
        long pos = BlockEntities.pack(1, 64, 2);
        furnace.slots().setSlot(Furnace.INPUT, stack(ItemTypes.IRON_ORE, 1));
        furnace.slots().setSlot(Furnace.OUTPUT, stack(ItemTypes.COBBLESTONE, 1));
        furnace.restoreState(100, 200, 100);

        furnace.tick(world, pos);

        assertEquals(0, furnace.cookTime(), "lit furnace should clear cook progress immediately when it cannot cook");
        assertEquals(99, furnace.burnTime(), "fuel should still burn down while lit");
    }

    @Test
    void unlitFurnaceWindsCookProgressDownGradually() {
        World world = new World(7L, "furnace-unlit-winddown");
        Furnace furnace = world.blockEntities().furnace(1, 64, 2);
        long pos = BlockEntities.pack(1, 64, 2);
        furnace.slots().setSlot(Furnace.INPUT, stack(ItemTypes.IRON_ORE, 1));
        furnace.restoreState(0, 0, 5);

        furnace.tick(world, pos);

        assertEquals(3, furnace.cookTime(), "unlit furnace should wind cook progress down by 2 per tick");
    }

    private static ServerPlayer player(World world, RecordingUser user, String name) {
        ServerPlayer player = new ServerPlayer(world, user, name, user.getProfile().getUUID());
        world.addEntity(player);
        return player;
    }

    private static final class RecordingUser extends User {
        private final List<WrapperPlayServerWindowItems> windowItems = new ArrayList<>();

        private RecordingUser(String name) {
            super(new Object(), ConnectionState.PLAY, ClientVersion.V_1_20,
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
            if (packet instanceof WrapperPlayServerWindowItems) {
                WrapperPlayServerWindowItems p = (WrapperPlayServerWindowItems) packet;
                List<ItemStack> copy = new ArrayList<>();
                for (ItemStack i : p.getItems()) copy.add(i == null ? null : i.copy());
                ItemStack carried = p.getCarriedItem().orElse(null);
                windowItems.add(new WrapperPlayServerWindowItems(p.getWindowId(), p.getStateId(), copy, carried == null ? null : carried.copy()));
            }
        }

        private WrapperPlayServerWindowItems lastWindowItems() {
            assertFalse(windowItems.isEmpty(), "expected WindowItems packet");
            return windowItems.get(windowItems.size() - 1);
        }
    }
}
