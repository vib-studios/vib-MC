package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Menu ids and slot layouts sent to clients of different generations. */
class WindowSessionTest {
    @Test
    void modernCraftingUsesTheNativeCraftingMenu() {
        WindowSession.Type crafting = WindowSession.Type.CRAFTING_TABLE;
        assertEquals(11, crafting.modernType(ClientVersion.V_1_21_4),
                "crafting was menu 11 before the crafter was inserted");
        assertEquals(12, crafting.modernType(ClientVersion.V_1_21_5));
        assertEquals(12, crafting.modernType(ClientVersion.V_26_3),
                "26.3 clients need the native 3x3 crafting menu, not a generic 9x2 window");
        assertEquals(10, crafting.topSize(), "one result slot plus a 3x3 grid");
    }

    @Test
    void chestAndFurnaceMenusFollowTheirVersionedIds() {
        assertEquals(2, WindowSession.Type.CHEST.modernType(ClientVersion.V_26_3));
        assertEquals(13, WindowSession.Type.FURNACE.modernType(ClientVersion.V_1_21_4));
        assertEquals(14, WindowSession.Type.FURNACE.modernType(ClientVersion.V_26_3));
    }

    @Test
    void legacyOpenWindowSlotCountsDescribeOnlyStorageContainers() {
        assertEquals(0, WindowSession.Type.CRAFTING_TABLE.legacySlotCount());
        assertEquals(27, WindowSession.Type.CHEST.legacySlotCount());
        assertEquals(0, WindowSession.Type.FURNACE.legacySlotCount());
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
