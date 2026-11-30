package net.vibmc.player.storage;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.nbt.serializer.DefaultNBTSerializer;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.inventory.Armor;
import net.vibmc.inventory.InventoryCodec;
import net.vibmc.player.GameMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerDataStorageUpgradeTest {
    @TempDir Path temporaryDirectory;

    @Test
    void readsLegacyV2PlayerDataAndRewritesInCurrentFormat() throws Exception {
        UUID uuid = UUID.randomUUID();
        Path directory = temporaryDirectory.resolve("playerdata-v2");
        Files.createDirectories(directory);
        Path file = directory.resolve(uuid + ".dat");
        ItemStack[] inventory = emptyStacks(36);
        inventory[4] = sword();
        ItemStack[] armor = emptyStacks(Armor.SLOTS);
        armor[Armor.HELMET] = ItemStack.builder().type(ItemTypes.DIAMOND_HELMET).amount(1)
                .version(ClientVersion.V_1_12_2).build();
        ItemStack offhand = ItemStack.builder().type(ItemTypes.COAL).amount(3)
                .version(ClientVersion.V_1_12_2).build();
        writeLegacyFile(file, 2, inventory, armor, offhand, 150, 2.5f);

        PlayerDataStorage storage = new PlayerDataStorage(directory);
        Optional<PlayerData> result = storage.read(uuid);
        assertTrue(result.isPresent(), "legacy player files must survive the format upgrade");
        PlayerData data = result.get();
        assertEquals("legacy_world", data.worldName);
        assertEquals(12.5, data.x);
        assertEquals(66.0, data.y);
        assertEquals(-8.25, data.z);
        assertEquals(GameMode.CREATIVE, data.gameMode);
        assertTrue(data.flying);
        assertEquals(4, data.heldItemSlot);
        assertEquals(ItemTypes.DIAMOND_SWORD, data.inventory[4].getType());
        assertEquals(2, data.inventory[4].getAmount());
        assertEquals(17, data.inventory[4].getDamageValue());
        assertEquals(new NBTString("yes"), data.inventory[4].getNBT().getTagOrNull("legacy"));
        assertEquals(ItemTypes.DIAMOND_HELMET, data.armor[Armor.HELMET].getType());
        assertEquals(ItemTypes.COAL, data.offhand.getType());
        assertEquals(150, data.airSupply);
        assertEquals(2.5f, data.exhaustion);

        storage.write(uuid, data);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            assertEquals(0x56495044, in.readInt());
            assertEquals(InventoryCodec.VERSION, in.readInt());
        }
        assertTrue(storage.read(uuid).isPresent());
        assertFalse(Files.exists(directory.resolve("corrupt")));
    }

    @Test
    void readsLegacyV1PlayerDataWithVanillaVitalsDefaults() throws Exception {
        UUID uuid = UUID.randomUUID();
        Path directory = temporaryDirectory.resolve("playerdata-v1");
        Files.createDirectories(directory);
        Path file = directory.resolve(uuid + ".dat");
        ItemStack[] inventory = emptyStacks(36);
        inventory[7] = ItemStack.builder().type(ItemTypes.DIRT).amount(9)
                .version(ClientVersion.V_1_12_2).build();
        writeLegacyFile(file, 1, inventory, null, null, 0, 0.0f);

        Optional<PlayerData> result = new PlayerDataStorage(directory).read(uuid);
        assertTrue(result.isPresent(), "v1 files predate vitals but must still load");
        PlayerData data = result.get();
        assertEquals(ItemTypes.DIRT, data.inventory[7].getType());
        assertEquals(9, data.inventory[7].getAmount());
        assertEquals(Armor.SLOTS, data.armor.length);
        assertTrue(Arrays.stream(data.armor).allMatch(ItemStack::isEmpty));
        assertTrue(data.offhand.isEmpty());
        assertEquals(300, data.airSupply);
        assertEquals(0.0f, data.exhaustion);
    }

    private static void writeLegacyFile(Path file, int version, ItemStack[] inventory,
                                        ItemStack[] armor, ItemStack offhand, int air,
                                        float exhaustion) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(file)))) {
            out.writeInt(0x56494250); // VIBP
            out.writeInt(version);
            InventoryCodec.writeString(out, "legacy_world");
            out.writeDouble(12.5);
            out.writeDouble(66.0);
            out.writeDouble(-8.25);
            out.writeFloat(90.0f);
            out.writeFloat(-10.0f);
            out.writeFloat(17.5f);
            out.writeByte(14);
            out.writeFloat(3.5f);
            out.writeByte(GameMode.CREATIVE.getId());
            out.writeBoolean(true);
            out.writeByte(4);
            out.writeByte(inventory.length);
            for (ItemStack item : inventory) writeOldItem(out, item);
            if (version == 2) {
                out.writeByte(armor.length);
                for (ItemStack item : armor) writeOldItem(out, item);
                writeOldItem(out, offhand);
                out.writeInt(air);
                out.writeFloat(exhaustion);
            }
        }
    }

    private static ItemStack[] emptyStacks(int size) {
        ItemStack[] stacks = new ItemStack[size];
        Arrays.fill(stacks, ItemStack.EMPTY);
        return stacks;
    }

    private static ItemStack sword() {
        ItemStack item = ItemStack.builder().type(ItemTypes.DIAMOND_SWORD).amount(2)
                .version(ClientVersion.V_1_12_2).build();
        item.setDamageValue(17);
        item.getOrCreateTag().setTag("legacy", new NBTString("yes"));
        return item;
    }

    private static void writeOldItem(DataOutputStream output, ItemStack item) throws IOException {
        if (item == null || item.isEmpty()) {
            output.writeBoolean(false);
            return;
        }
        output.writeBoolean(true);
        InventoryCodec.writeString(output, item.getType().getName().toString());
        output.writeInt(item.getAmount());
        output.writeInt(item.getDamageValue());
        if (item.getNBT() == null) {
            output.writeBoolean(false);
            return;
        }
        output.writeBoolean(true);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream nbt = new DataOutputStream(bytes)) {
            DefaultNBTSerializer.INSTANCE.serializeTag(nbt, item.getNBT(), true);
        }
        byte[] payload = bytes.toByteArray();
        output.writeInt(payload.length);
        output.write(payload);
    }
}
