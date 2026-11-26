package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Client-specific item substitution for modern drops on legacy connections. */
class ClientItemsTest {
    private static ItemStack stack(com.github.retrooper.packetevents.protocol.item.type.ItemType type) {
        return ItemStack.builder().type(type).amount(3).version(ClientVersion.V_26_3).build();
    }

    @Test
    void rawIronBecomesOreForLegacyClients() {
        assertEquals(ItemTypes.IRON_ORE,
                ClientItems.sanitize(stack(ItemTypes.RAW_IRON), ClientVersion.V_1_12_2).getType());
        assertEquals(ItemTypes.RAW_IRON,
                ClientItems.sanitize(stack(ItemTypes.RAW_IRON), ClientVersion.V_26_3).getType());
    }

    @Test
    void unsupportedItemsAreNotSent() {
        assertEquals(true, ClientItems.sanitize(stack(ItemTypes.RAW_IRON_BLOCK),
                ClientVersion.V_1_12_2).isEmpty());
    }
}
