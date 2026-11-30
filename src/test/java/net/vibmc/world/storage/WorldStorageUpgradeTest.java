package net.vibmc.world.storage;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.nbt.serializer.DefaultNBTSerializer;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.entity.Entity;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.inventory.InventoryCodec;
import net.vibmc.world.BlockEntities;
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
import java.util.Collections;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldStorageUpgradeTest {
    @Test
    void readsLegacyV1ContainerFileAndRewritesInCurrentFormat(@TempDir Path dir) throws Exception {
        Path world = dir.resolve("world");
        Files.createDirectories(world);
        Path containers = world.resolve("containers.dat");
        ItemStack sword = ItemStack.builder().type(ItemTypes.DIAMOND_SWORD).amount(2)
                .version(ClientVersion.V_1_12_2).build();
        sword.setDamageValue(17);
        sword.getOrCreateTag().setTag("legacy", new NBTString("yes"));
        long chestPos = BlockEntities.pack(1, 64, 2);
        long furnacePos = BlockEntities.pack(1, 65, 2);

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(containers))))) {
            out.writeInt(0x56424354); // VBCT
            out.writeInt(1); // pre-InventoryCodec framing
            out.writeInt(1);
            out.writeLong(chestPos);
            out.writeInt(1);
            writeOldItem(out, sword);
            out.writeInt(1);
            out.writeLong(furnacePos);
            out.writeInt(3);
            for (int slot = 0; slot < 3; slot++) writeOldItem(out, ItemStack.EMPTY);
            out.writeInt(10);
            out.writeInt(20);
            out.writeInt(30);
        }

        WorldStorage storage = new WorldStorage(world.toString());
        BlockEntities restored = new BlockEntities();
        storage.readContainers(restored);

        assertNotNull(restored.existing(1, 64, 2));
        ItemStack item = restored.existing(1, 64, 2).getSlot(0);
        assertEquals(ItemTypes.DIAMOND_SWORD, item.getType());
        assertEquals(2, item.getAmount());
        assertEquals(17, item.getDamageValue());
        assertEquals(new NBTString("yes"), item.getNBT().getTagOrNull("legacy"));
        assertNotNull(restored.allFurnaces().get(furnacePos));

        storage.writeContainers(restored);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(containers))))) {
            assertEquals(0x56424354, in.readInt());
            assertEquals(2, in.readInt());
        }
    }

    @Test
    void emptySnapshotsReplaceExistingFilesWithValidSnapshots(@TempDir Path dir) throws Exception {
        WorldStorage storage = new WorldStorage(dir.resolve("world").toString());
        BlockEntities entities = new BlockEntities();
        entities.container(1, 64, 2, "Chest", BlockEntities.CHEST_SIZE)
                .setSlot(0, ItemStack.builder().type(ItemTypes.DIAMOND).amount(4)
                        .version(ClientVersion.V_1_12_2).build());
        storage.writeContainers(entities);
        storage.writeEntities(Collections.<Entity>singletonList(new ItemEntity(null,
                ItemStack.builder().type(ItemTypes.COAL).amount(1)
                        .version(ClientVersion.V_1_12_2).build(), 1, 64, 2, null)));

        Path containers = storage.worldDir().resolve("containers.dat");
        Path entitiesFile = storage.worldDir().resolve("entities.dat");
        assertTrue(Files.exists(containers));
        assertTrue(Files.exists(entitiesFile));

        storage.writeContainers(new BlockEntities());
        storage.writeEntities(Collections.<Entity>emptyList());

        assertTrue(Files.exists(containers), "empty snapshot must replace, not delete, an existing file");
        assertTrue(Files.exists(entitiesFile), "empty snapshot must replace, not delete, an existing file");
        BlockEntities empty = new BlockEntities();
        storage.readContainers(empty);
        assertTrue(empty.all().isEmpty());
        assertTrue(empty.allFurnaces().isEmpty());
        assertTrue(storage.readEntities(null).isEmpty());
        try (Stream<Path> files = Files.walk(dir)) {
            assertTrue(files.noneMatch(path -> path.getFileName().toString().endsWith(".tmp")));
        }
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
