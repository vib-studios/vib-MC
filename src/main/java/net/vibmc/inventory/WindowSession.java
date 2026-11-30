package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.crafting.CraftingGrid;
import net.vibmc.world.Furnace;

/**
 * One open container window.
 *
 * <p>Layout is derived from the menu, never from the PacketEvents server version. Container
 * windows consist of {@code topSize} menu slots followed by the player's 27 main-inventory slots
 * and 9 hotbar slots. The offhand and the personal 2x2 crafting grid are only present in the
 * player's own window (id 0), so they are deliberately excluded here.</p>
 */
public final class WindowSession {
    public enum Type {
        CRAFTING_TABLE("minecraft:crafting_table", 0, 11, "Crafting", 10),
        CHEST("minecraft:chest", 27, 2, "Chest", 27),
        FURNACE("minecraft:furnace", 0, 13, "Furnace", 3);

        private final String legacyId;
        private final int legacySlots;
        private final int modernId;
        private final String title;
        private final int topSize;

        Type(String legacyId, int legacySlots, int modernId, String title, int topSize) {
            this.legacyId = legacyId;
            this.legacySlots = legacySlots;
            this.modernId = modernId;
            this.title = title;
            this.topSize = topSize;
        }

        public String legacyId() {
            return legacyId;
        }

        public int legacySlots() {
            return legacySlots;
        }

        /**
         * Menu registry id sent in Open Screen. Minecraft inserted crafter_3x3 into the menu
         * registry in 1.20.3, shifting crafting/furnace up by one.
         */
        public int modernType(ClientVersion version) {
            boolean crafter = version != null && version.isNewerThanOrEquals(ClientVersion.V_1_20_3);
            switch (this) {
                case CRAFTING_TABLE: return crafter ? 12 : 11;
                case CHEST: return 2;
                case FURNACE: return crafter ? 14 : 13;
                default: throw new AssertionError(this);
            }
        }

        public String title() {
            return title;
        }

        /** Menu-owned slots before the player inventory. */
        public int topSize() {
            return topSize;
        }
    }

    /** Sentinel for windows not backed by a block entity position. 0L is a valid packed (0,0,0). */
    public static final long NO_BLOCK_POSITION = Long.MIN_VALUE;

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

    public boolean isBlockBacked() {
        return blockPosition != NO_BLOCK_POSITION;
    }

    public int windowId() {
        return windowId;
    }

    public Type type() {
        return type;
    }

    public Inventory container() {
        return container;
    }

    public CraftingGrid grid() {
        return grid;
    }

    public long blockPosition() {
        return blockPosition;
    }

    /** Total slots sent in Window Items for this menu. */
    public int size() {
        return type.topSize() + 36;
    }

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
