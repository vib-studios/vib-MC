package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;

import java.util.Arrays;
import java.util.Objects;

/**
 * A fixed-size, server-owned list of item stacks.
 *
 * <p>Slots are always stored as immutable copies. Callers cannot mutate inventory state through
 * a returned stack or through {@link #getSlots()}; every change goes through {@link #setSlot} so
 * the owner can resync clients and persist the result.</p>
 */
public final class Inventory {
    private final ItemStack[] slots;
    private final String title;

    public Inventory(String title, int size) {
        if (size <= 0) throw new IllegalArgumentException("size must be positive");
        this.title = Objects.requireNonNull(title, "title");
        this.slots = new ItemStack[size];
        clear();
    }

    public ItemStack getSlot(int index) {
        check(index);
        return slots[index].copy();
    }

    public void setSlot(int index, ItemStack item) {
        check(index);
        slots[index] = normalize(item);
    }

    /** Adds as much as possible and returns the amount that did not fit. */
    public int addItem(ItemStack item) {
        if (item == null || item.isEmpty()) return 0;
        int remaining = item.getAmount();
        int max = item.getType().getMaxAmount();
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            ItemStack existing = slots[slot];
            if (!similar(existing, item)) continue;
            int space = max - existing.getAmount();
            if (space <= 0) continue;
            int moved = Math.min(space, remaining);
            slots[slot] = withAmount(existing, existing.getAmount() + moved);
            remaining -= moved;
        }
        for (int slot = 0; slot < slots.length && remaining > 0; slot++) {
            if (!slots[slot].isEmpty()) continue;
            int moved = Math.min(max, remaining);
            slots[slot] = withAmount(item, moved);
            remaining -= moved;
        }
        return remaining;
    }

    /** How many of this item {@link #addItem} could store right now. */
    public int spaceFor(ItemStack item) {
        if (item == null || item.isEmpty()) return 0;
        int max = item.getType().getMaxAmount();
        int space = 0;
        for (ItemStack existing : slots) {
            if (existing.isEmpty()) space += max;
            else if (similar(existing, item)) space += Math.max(0, max - existing.getAmount());
        }
        return space;
    }

    /** Alias for spaceFor - how many of this item can fit. */
    public int roomFor(ItemStack item) {
        return spaceFor(item);
    }

    public void removeItem(int index, int amount) {
        check(index);
        if (amount <= 0 || slots[index].isEmpty()) return;
        int remaining = slots[index].getAmount() - amount;
        slots[index] = remaining > 0 ? withAmount(slots[index], remaining) : ItemStack.EMPTY;
    }

    public boolean hasItem(ItemType type, int amount) {
        return countItem(type) >= amount;
    }

    public int countItem(ItemType type) {
        int count = 0;
        for (ItemStack stack : slots) {
            if (!stack.isEmpty() && stack.getType() == type) count += stack.getAmount();
        }
        return count;
    }

    public void clear() {
        Arrays.fill(slots, ItemStack.EMPTY);
    }

    public String getTitle() {
        return title;
    }

    public int getSize() {
        return slots.length;
    }

    public ItemStack[] getSlots() {
        ItemStack[] copy = new ItemStack[slots.length];
        for (int i = 0; i < slots.length; i++) copy[i] = slots[i].copy();
        return copy;
    }

    /** Replaces the whole content from a snapshot without copying the caller's array. */
    public void load(ItemStack[] contents) {
        if (contents == null || contents.length != slots.length) {
            throw new IllegalArgumentException("inventory snapshot has the wrong size");
        }
        for (int slot = 0; slot < slots.length; slot++) slots[slot] = normalize(contents[slot]);
    }

    public static boolean similar(ItemStack first, ItemStack second) {
        if (first == null || second == null || first.isEmpty() || second.isEmpty()) return false;
        return first.getType() == second.getType()
                && first.getDamageValue() == second.getDamageValue()
                && Objects.equals(first.getNBT(), second.getNBT())
                && Objects.equals(first.getComponents(), second.getComponents());
    }

    public static ItemStack normalize(ItemStack item) {
        return item == null || item.isEmpty() ? ItemStack.EMPTY : item.copy();
    }

    private static ItemStack withAmount(ItemStack item, int amount) {
        ItemStack copy = item.copy();
        copy.setAmount(amount);
        return copy;
    }

    private void check(int index) {
        if (index < 0 || index >= slots.length) {
            throw new IndexOutOfBoundsException("slot " + index + " is outside inventory size " + slots.length);
        }
    }
}
