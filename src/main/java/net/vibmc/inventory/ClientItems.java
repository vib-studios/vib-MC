package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;

/**
 * Converts stored items into something a particular client can display.
 *
 * <p>The world uses modern item semantics, so iron ore now yields raw iron. Clients before 1.17
 * have no raw item, so they receive the ore block instead; the server still stores and smelts the
 * raw item. Anything else unknown to the recipient is dropped rather than sent as an invalid id.</p>
 */
public final class ClientItems {
    private ClientItems() {}

    public static ItemStack sanitize(ItemStack stack, ClientVersion version) {
        if (stack == null || stack.isEmpty()) return ItemStack.EMPTY;
        ClientVersion target = version == null ? ClientVersion.getLatest() : version;
        ItemStack visible = legacySubstitute(stack, target);
        if (visible.getType() == null) return ItemStack.EMPTY;
        try {
            if (visible.getType().getId(target) < 0) return ItemStack.EMPTY;
            if (visible.getAmount() <= 0 || visible.getAmount() > 127) {
                ItemStack copy = visible.copy();
                copy.setAmount(1);
                visible = copy;
            }
            return visible;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static ItemStack legacySubstitute(ItemStack stack, ClientVersion version) {
        if (!version.isOlderThan(ClientVersion.V_1_17)) return stack;
        ItemType replacement = null;
        if (stack.getType() == ItemTypes.RAW_IRON) replacement = ItemTypes.IRON_ORE;
        else if (stack.getType() == ItemTypes.RAW_GOLD) replacement = ItemTypes.GOLD_ORE;
        if (replacement == null) return stack;
        return ItemStack.builder().type(replacement).amount(stack.getAmount())
                .nbt(stack.getNBT()).version(version).build();
    }
}
