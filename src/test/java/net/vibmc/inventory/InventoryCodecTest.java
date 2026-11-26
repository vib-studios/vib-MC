package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The shared on-disk item format used by players and world containers. */
class InventoryCodecTest {
    @Test
    void stacksRoundTripWithDamageAndNbt() throws Exception {
        ItemStack sword = ItemStack.builder().type(ItemTypes.DIAMOND_SWORD).amount(1)
                .version(ClientVersion.V_1_12_2).build();
        sword.setDamageValue(27);
        sword.getOrCreateTag().setTag("owner", new NBTString("tester"));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        InventoryCodec.writeHeader(output, InventoryCodec.MAGIC);
        InventoryCodec.writeSlots(output, new ItemStack[]{ItemStack.EMPTY, sword});
        output.flush();

        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(true, InventoryCodec.readHeader(input, InventoryCodec.MAGIC));
        ItemStack[] restored = InventoryCodec.readSlots(input, 2);
        assertEquals(ItemTypes.DIAMOND_SWORD, restored[1].getType());
        assertEquals(27, restored[1].getDamageValue());
        assertEquals(new NBTString("tester"), restored[1].getNBT().getTagOrNull("owner"));
        assertEquals(true, restored[0].isEmpty());
    }

    @Test
    void headerRejectsAnObsoleteVersion() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeInt(InventoryCodec.MAGIC);
        output.writeInt(InventoryCodec.VERSION + 1);
        output.flush();

        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assertEquals(false, InventoryCodec.readHeader(input, InventoryCodec.MAGIC));
    }
}
