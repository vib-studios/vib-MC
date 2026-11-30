package net.vibmc.inventory;

import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Menu ids and slot layouts sent to clients of different generations. */
class WindowSessionTest {
    @Test
    void modernCraftingUsesTheNativeCraftingMenu() {
        WindowSession.Type crafting = WindowSession.Type.CRAFTING_TABLE;
        assertEquals(11, crafting.modernType(ClientVersion.V_1_20_2),
                "crafting was menu 11 before the crafter was inserted");
        assertEquals(12, crafting.modernType(ClientVersion.V_1_20_3));
        assertEquals(12, crafting.modernType(ClientVersion.V_1_21_4));
        assertEquals(12, crafting.modernType(ClientVersion.V_26_3),
                "26.3 clients need the native 3x3 crafting menu, not a generic 9x2 window");
        assertEquals(10, crafting.topSize(), "one result slot plus a 3x3 grid");
    }

    @Test
    void chestAndFurnaceMenusFollowTheirVersionedIds() {
        assertEquals(2, WindowSession.Type.CHEST.modernType(ClientVersion.V_26_3));
        assertEquals(13, WindowSession.Type.FURNACE.modernType(ClientVersion.V_1_20_2));
        assertEquals(14, WindowSession.Type.FURNACE.modernType(ClientVersion.V_1_20_3));
        assertEquals(14, WindowSession.Type.FURNACE.modernType(ClientVersion.V_1_21_4));
        assertEquals(14, WindowSession.Type.FURNACE.modernType(ClientVersion.V_26_3));
    }

    @Test
    void legacyOpenWindowSlotCountsDescribeOnlyStorageContainers() {
        assertEquals(0, WindowSession.Type.CRAFTING_TABLE.legacySlots());
        assertEquals(27, WindowSession.Type.CHEST.legacySlots());
        assertEquals(0, WindowSession.Type.FURNACE.legacySlots());
    }

    @Test
    void openWindowCarriesBothLegacyAndModernFields() {
        WrapperPlayServerOpenWindow modern = WindowService.openPacket(2,
                WindowSession.Type.CRAFTING_TABLE, ClientVersion.V_26_3, Component.text("Crafting"));
        assertEquals(12, modern.getType(), "26.3 opens the native 3x3 crafting menu");
        assertEquals("minecraft:crafting_table", modern.getLegacyType());
        assertEquals(0, modern.getLegacySlots());

        WrapperPlayServerOpenWindow legacy = WindowService.openPacket(3,
                WindowSession.Type.CHEST, ClientVersion.V_1_12_2, Component.text("Chest"));
        assertEquals(2, legacy.getType(), "the modern id is still populated for proxy translation");
        assertEquals("minecraft:chest", legacy.getLegacyType());
        assertEquals(27, legacy.getLegacySlots());
    }

    @Test
    void openWindowSerializesTheNativeMenuIdForModernClients() {
        ClientVersion version = ClientVersion.V_26_3;
        WrapperPlayServerOpenWindow packet = WindowService.openPacket(2,
                WindowSession.Type.CRAFTING_TABLE, version, Component.text("Crafting"));

        ByteBuf buffer = Unpooled.buffer();
        packet.setClientVersion(version);
        packet.setServerVersion(ServerVersion.V_26_3);
        packet.setBuffer(buffer);
        packet.write();

        PacketWrapper<?> reader = PacketWrapper.createUniversalPacketWrapper(buffer,
                ServerVersion.V_26_3);
        assertEquals(2, reader.readContainerId());
        assertEquals(12, reader.readVarInt(),
                "the bytes on the wire must select the native 3x3 crafting menu");
        buffer.release();
    }

    @Test
    void craftingAndSmeltingOutputsCannotBeFilled() {
        WindowSession crafting = new WindowSession(1, WindowSession.Type.CRAFTING_TABLE, null, null, 0L);
        assertTrue(crafting.isResultSlot(0));
        assertFalse(crafting.isResultSlot(1));

        WindowSession furnace = new WindowSession(2, WindowSession.Type.FURNACE,
                new Inventory("Furnace", 3), null, 0L);
        assertFalse(furnace.isResultSlot(0), "input is a normal slot");
        assertTrue(furnace.isResultSlot(2), "the smelted item is an output");
    }
}
