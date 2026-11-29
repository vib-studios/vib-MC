package net.vibmc.registry;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ViaMappingsSparseMappingTest {
    @Test
    void decodesDenseItemsDespiteSparsePackedKeys() throws Exception {
        NBTCompound root = ViaMappings.get().loadNbt("mappings-1.12to1.13.nbt");

        // This section stores 1.12 item/damage pairs as sparse packed keys past `size`.
        // Decoding must ignore those keys instead of throwing an ArrayIndexOutOfBoundsException.
        int[] items = ViaMappings.get().decodeMapping(root, "items");

        assertNotNull(items);
        assertEquals(687, items.length);
        assertEquals(0, items[0]);
        assertEquals(1, items[16]);
        assertEquals(2, items[17]);
    }

    @Test
    void shiftsWithNoEntriesDecodeAsIdentity() throws Exception {
        NBTCompound section = new NBTCompound();
        section.setTag("version", new com.github.retrooper.packetevents.protocol.nbt.NBTInt(2));
        section.setTag("size", new com.github.retrooper.packetevents.protocol.nbt.NBTInt(5));
        section.setTag("mappedSize", new com.github.retrooper.packetevents.protocol.nbt.NBTInt(5));
        section.setTag("id", new com.github.retrooper.packetevents.protocol.nbt.NBTByte((byte) 1));
        section.setTag("val", new com.github.retrooper.packetevents.protocol.nbt.NBTByteArray(new byte[0]));

        NBTCompound root = new NBTCompound();
        root.setTag("version", new com.github.retrooper.packetevents.protocol.nbt.NBTInt(2));
        root.setTag("blockstates", section);

        int[] mapped = ViaMappings.get().decodeMapping(root, "blockstates");
        assertEquals(5, mapped.length);
        for (int i = 0; i < mapped.length; i++) {
            assertEquals(i, mapped[i], "id " + i);
        }
    }
}
