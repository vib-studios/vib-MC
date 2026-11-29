package net.vibmc.network.packetevents;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class HeldItemChangeParityTest {
    private static ServerPlayer player(long seed) {
        return new ServerPlayer(new World(seed, "held-item-parity"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void validHotbarSlotIsApplied() {
        ServerPlayer player = player(1L);

        VibGameplayPacketListener.handleHeldItemChange(player, 4);

        assertEquals(4, player.getHeldItemSlot());
    }

    @Test
    void outOfRangeHotbarSlotsAreIgnored() {
        ServerPlayer player = player(2L);
        VibGameplayPacketListener.handleHeldItemChange(player, 4);

        for (int slot : new int[]{-1, 9, 999}) {
            assertDoesNotThrow(() -> VibGameplayPacketListener.handleHeldItemChange(player, slot));
            assertEquals(4, player.getHeldItemSlot(), "invalid slot must not change the selected hotbar slot");
        }
    }
}
