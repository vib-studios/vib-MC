package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBT;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTLimiter;
import com.github.retrooper.packetevents.protocol.nbt.serializer.DefaultNBTSerializer;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The only on-disk item format used by vib-MC.
 *
 * <p>Player data and world containers both call these methods, so a stack can never be written
 * by one subsystem and read differently by another. The format is deliberately versioned: an
 * incompatible file is discarded rather than partially restored. The server owns its data, so
 * losing old slots is preferable to loading a corrupted inventory.</p>
 */
public final class InventoryCodec {
    /** "VIST" — inventory storage. */
    public static final int MAGIC = 0x56495354;
    public static final int VERSION = 1;
    private static final int MAX_SLOTS = 512;
    private static final int MAX_NBT_BYTES = 1 << 20;
    private static final int MAX_NAME_BYTES = 32767;

    private InventoryCodec() {}

    public static void writeHeader(DataOutput output, int magic) throws IOException {
        output.writeInt(magic);
        output.writeInt(VERSION);
    }

    /**
     * Returns true when the stream carries a readable inventory header. Callers that get false
     * delete the file instead of guessing at an obsolete layout.
     */
    public static boolean readHeader(DataInput input, int magic) throws IOException {
        return input.readInt() == magic && input.readInt() == VERSION;
    }

    public static void writeSlots(DataOutput output, ItemStack[] slots) throws IOException {
        if (slots == null || slots.length > MAX_SLOTS) throw new IOException("invalid slot count");
        output.writeShort(slots.length);
        for (ItemStack slot : slots) writeStack(output, slot);
    }

    public static ItemStack[] readSlots(DataInput input) throws IOException {
        return readSlotArray(input, input.readUnsignedShort());
    }

    public static ItemStack[] readSlots(DataInput input, int expectedSize) throws IOException {
        int count = input.readUnsignedShort();
        if (count != expectedSize) throw new IOException("expected " + expectedSize + " slots, found " + count);
        return readSlotArray(input, count);
    }

    private static ItemStack[] readSlotArray(DataInput input, int count) throws IOException {
        if (count > MAX_SLOTS) throw new IOException("too many slots");
        ItemStack[] slots = new ItemStack[count];
        for (int slot = 0; slot < count; slot++) slots[slot] = readStack(input);
        return slots;
    }

    public static void writeStack(DataOutput output, ItemStack item) throws IOException {
        if (item == null || item.isEmpty()) {
            output.writeBoolean(false);
            return;
        }
        ItemType type = item.getType();
        if (type == null || type == ItemTypes.AIR || item.getAmount() <= 0 || item.getAmount() > 127) {
            throw new IOException("invalid item stack");
        }
        output.writeBoolean(true);
        writeString(output, type.getName().toString());
        output.writeByte(item.getAmount());
        output.writeShort(item.getDamageValue());
        NBTCompound tag = item.getNBT();
        if (tag == null) {
            output.writeBoolean(false);
            return;
        }
        output.writeBoolean(true);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream nbtOutput = new DataOutputStream(bytes)) {
            DefaultNBTSerializer.INSTANCE.serializeTag(nbtOutput, tag, true);
        }
        byte[] payload = bytes.toByteArray();
        if (payload.length > MAX_NBT_BYTES) throw new IOException("item NBT exceeds size limit");
        output.writeInt(payload.length);
        output.write(payload);
    }

    public static ItemStack readStack(DataInput input) throws IOException {
        if (!input.readBoolean()) return ItemStack.EMPTY;
        String name = readString(input);
        ItemType type = ItemTypes.getByName(name);
        if (type == null || type == ItemTypes.AIR) throw new IOException("unknown item type " + name);
        int amount = input.readUnsignedByte();
        if (amount <= 0) throw new IOException("invalid item amount");
        int damage = input.readUnsignedShort();
        NBTCompound tag = null;
        if (input.readBoolean()) {
            int length = input.readInt();
            if (length < 0 || length > MAX_NBT_BYTES) throw new IOException("invalid item NBT length");
            byte[] payload = new byte[length];
            input.readFully(payload);
            try (DataInputStream nbtInput = new DataInputStream(new ByteArrayInputStream(payload))) {
                NBT decoded = DefaultNBTSerializer.INSTANCE.deserializeTag(NBTLimiter.noop(), nbtInput, true);
                if (!(decoded instanceof NBTCompound)) throw new IOException("item tag is not a compound");
                tag = (NBTCompound) decoded;
            }
        }
        ItemStack item = ItemStack.builder().type(type).amount(amount)
                .version(ClientVersion.getLatest()).nbt(tag).build();
        item.setDamageValue(damage);
        return item;
    }

    /** Reads the pre-InventoryCodec stack layout: int amount/damage and an optional NBT payload. */
    public static ItemStack readLegacyStack(DataInput input) throws IOException {
        if (!input.readBoolean()) return ItemStack.EMPTY;
        String name = readString(input);
        ItemType type = ItemTypes.getByName(name);
        if (type == null || type == ItemTypes.AIR) throw new IOException("unknown item type " + name);
        int amount = input.readInt();
        int damage = input.readInt();
        if (amount <= 0 || amount > 127) throw new IOException("invalid item amount");
        NBTCompound tag = null;
        if (input.readBoolean()) {
            int length = input.readInt();
            if (length < 0 || length > MAX_NBT_BYTES) throw new IOException("invalid item NBT length");
            byte[] payload = new byte[length];
            input.readFully(payload);
            try (DataInputStream nbtInput = new DataInputStream(new ByteArrayInputStream(payload))) {
                NBT decoded = DefaultNBTSerializer.INSTANCE.deserializeTag(NBTLimiter.noop(), nbtInput, true);
                if (!(decoded instanceof NBTCompound)) throw new IOException("item tag is not a compound");
                tag = (NBTCompound) decoded;
            }
        }
        ItemStack item = ItemStack.builder().type(type).amount(amount)
                .version(ClientVersion.V_1_12_2).nbt(tag).build();
        item.setDamageValue(damage);
        return item;
    }

    public static void writeString(DataOutput output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_NAME_BYTES) throw new IOException("string is too long");
        output.writeShort(bytes.length);
        output.write(bytes);
    }

    public static String readString(DataInput input) throws IOException {
        int length = input.readUnsignedShort();
        if (length > MAX_NAME_BYTES) throw new IOException("string is too long");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
