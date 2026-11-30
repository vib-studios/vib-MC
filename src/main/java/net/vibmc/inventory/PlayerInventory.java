package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.crafting.CraftingGrid;

import java.util.Arrays;

/**
 * Everything a player owns, in one authoritative model.
 *
 * <p>The vanilla player window is a projection of these fields: result + 2x2 grid, armour,
 * main inventory, hotbar and (since 1.9) offhand. Container windows reuse the main inventory
 * and hotbar but deliberately omit the crafting and armour slots.</p>
 */
public final class PlayerInventory {
    public static final int MAIN_SLOTS = 36;
    public static final int HOTBAR_SLOTS = 9;
    public static final int WINDOW_SLOTS_MODERN = 46;
    public static final int WINDOW_SLOTS_LEGACY = 45;

    private final Inventory main;
    private final ItemStack[] armor = new ItemStack[Armor.SLOTS];
    private final CraftingGrid crafting = new CraftingGrid(2);
    private ItemStack offhand = ItemStack.EMPTY;
    private ItemStack carried = ItemStack.EMPTY;
    private int stateId;

    public PlayerInventory() {
        this.main = new Inventory("Inventory", MAIN_SLOTS);
        clear();
    }

    public Inventory main() {
        return main;
    }

    public CraftingGrid crafting() {
        return crafting;
    }

    public ItemStack[] armor() {
        ItemStack[] copy = new ItemStack[armor.length];
        for (int slot = 0; slot < armor.length; slot++) copy[slot] = armor[slot].copy();
        return copy;
    }

    public ItemStack getArmor(int slot) {
        return slot < 0 || slot >= armor.length ? ItemStack.EMPTY : armor[slot].copy();
    }

    public void setArmor(int slot, ItemStack item) {
        if (slot < 0 || slot >= armor.length) return;
        armor[slot] = copy(item);
    }

    public ItemStack offhand() {
        return offhand.copy();
    }

    public void setOffhand(ItemStack item) {
        offhand = copy(item);
    }

    public ItemStack carried() {
        return carried.copy();
    }

    public void setCarried(ItemStack item) {
        carried = copy(item);
    }

    public int stateId() {
        return stateId;
    }

    public int nextStateId() {
        stateId = stateId == Integer.MAX_VALUE ? 1 : stateId + 1;
        return stateId;
    }

    /** Number of slots in the vanilla inventory window for a client of this generation. */
    public static int windowSlots(ClientVersion version) {
        return version != null && version.isOlderThan(ClientVersion.V_1_9)
                ? WINDOW_SLOTS_LEGACY : WINDOW_SLOTS_MODERN;
    }

    /** Reads a slot from the vanilla inventory window (window id 0). */
    public ItemStack windowSlot(int slot) {
        if (slot == 0) return crafting.getResult();
        if (slot >= 1 && slot <= 4) return crafting.getSlot(slot - 1);
        if (slot >= 5 && slot <= 8) return getArmor(slot - 5);
        if (slot >= 9 && slot <= 35) return main.getSlot(slot);
        if (slot >= 36 && slot <= 44) return main.getSlot(slot - 36);
        if (slot == 45) return offhand();
        return ItemStack.EMPTY;
    }

    /** Writes a slot of the vanilla inventory window. Result slot 0 is read-only. */
    public void setWindowSlot(int slot, ItemStack item) {
        if (slot >= 1 && slot <= 4) crafting.setSlot(slot - 1, item);
        else if (slot >= 5 && slot <= 8) setArmor(slot - 5, item);
        else if (slot >= 9 && slot <= 35) main.setSlot(slot, item);
        else if (slot >= 36 && slot <= 44) main.setSlot(slot - 36, item);
        else if (slot == 45) setOffhand(item);
    }

    /** Snapshot used by player-data storage. */
    public ItemStack[] inventorySnapshot() {
        return main.getSlots();
    }

    public void loadSnapshot(ItemStack[] contents, ItemStack[] worn, ItemStack heldOffhand) {
        clear();
        if (contents != null) {
            int length = Math.min(contents.length, MAIN_SLOTS);
            for (int slot = 0; slot < length; slot++) main.setSlot(slot, contents[slot]);
        }
        if (worn != null) {
            int length = Math.min(worn.length, armor.length);
            for (int slot = 0; slot < length; slot++) armor[slot] = copy(worn[slot]);
        }
        offhand = copy(heldOffhand);
    }

    public void clear() {
        main.clear();
        Arrays.fill(armor, ItemStack.EMPTY);
        offhand = ItemStack.EMPTY;
        carried = ItemStack.EMPTY;
        stateId = 0;
    }

    private static ItemStack copy(ItemStack item) {
        return item == null || item.isEmpty() ? ItemStack.EMPTY : item.copy();
    }
}
