package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.util.Vector3i;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.GameMode;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PickItemFromBlockParityTest {
    private static ServerPlayer player(long seed) {
        return new ServerPlayer(new World(seed, "pick-block-parity"), null, "Tester", UUID.randomUUID());
    }

    @Test
    void pickFromBlockWithNullUserDoesNotThrowAndPicksInCreative() {
        ServerPlayer player = player(1L);
        player.setGameMode(GameMode.CREATIVE);
        World world = player.getWorld();
        world.setBlockAt(10, 64, 10, Blocks.state("stone"));

        assertDoesNotThrow(() -> VibGameplayPacketListener.handlePickItemFromBlock(player,
                new Vector3i(10, 64, 10), false));

        assertEquals(ItemTypes.STONE, player.getInventory().getSlot(player.getHeldItemSlot()).getType(),
                "creative pick-block should place the block item into the selected hotbar slot");
    }
}
