package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.crafting.CraftingGrid;
import net.vibmc.world.Furnace;

/**
 * An open container window. Slot indices follow the vanilla layout for the window type: the
 * container's own slots come first, then the player's main inventory, then their hotbar.
 */
public final class WindowSession {
    public enum Type {
        CRAFTING_TABLE("minecraft:crafting_table", "Crafting", 10, 0),
        CHEST("minecraft:chest", "Chest", 27, 27),
        FURNACE("minecraft:furnace", "Furnace", 3, 0);

        private final String legacyId;
        private final String title;
        private final int topSize;
        private final int legacySlotCount;

        Type(String legacyId, String title, int topSize, int legacySlotCount) {
            this.legacyId = legacyId;
            this.title = title;
            this.topSize = topSize;
            this.legacySlotCount = legacySlotCount;
        }

        public String legacyId() { return legacyId; }

        /**
         * Menu registry id sent in Open Screen. Minecraft inserted crafter_3x3 into the menu
         * registry in 1.20.3, shifting crafting/furnace up by one.
         */
        public int modernType(ClientVersion version) {
            boolean crafter = version.isNewerThanOrEquals(ClientVersion.V_1_20_3);
            switch (this) {
                case CRAFTING_TABLE: return crafter ? 12 : 11;
                case CHEST: return 2;
                case FURNACE: return crafter ? 14 : 13;
                default: throw new AssertionError(this);
            }
        }

        public String title() { return title; }
        /** Slots belonging to the container itself, before the player's inventory. */
        public int topSize() { return topSize; }
        /** Legacy Open Window slot count: zero for every non-storage container. */
        public int legacySlotCount() { return legacySlotCount; }
    }

    private final int windowId;
    private final Type type;
    private final Inventory container;
    private final CraftingGrid grid;
    private final long blockPosition;

    public WindowSession(int windowId, Type type, Inventory container, CraftingGrid grid, long blockPosition) {
        this.windowId = windowId;
        this.type = type;
        this.container = container;
        this.grid = grid;
        this.blockPosition = blockPosition;
    }

    public int windowId() { return windowId; }
    public Type type() { return type; }
    public Inventory container() { return container; }
    public CraftingGrid grid() { return grid; }
    public long blockPosition() { return blockPosition; }
    public int size() { return type.topSize() + 36; }

    /** True for a crafting or smelting output, which can be taken from but never placed into. */
    public boolean isResultSlot(int slot) {
        if (type == Type.CRAFTING_TABLE) return slot == 0;
        if (type == Type.FURNACE) return slot == Furnace.OUTPUT;
        return false;
    }

    public ItemStack getTop(int slot) {
        if (type == Type.CRAFTING_TABLE) {
            return slot == 0 ? grid.getResult() : grid.getSlot(slot - 1);
        }
        return container.getSlot(slot);
    }

    public void setTop(int slot, ItemStack item) {
        if (type == Type.CRAFTING_TABLE) {
            if (slot > 0) grid.setSlot(slot - 1, item);
            return;
        }
        container.setSlot(slot, item);
    }
}
