package net.vibmc.player.storage;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.player.GameMode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDataStorageTest {
    @TempDir Path temporaryDirectory;

    @Test
    void completePlayerStateAndItemNbtRoundTrip() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        ItemStack sword = ItemStack.builder().type(ItemTypes.DIAMOND_SWORD).amount(1)
                .version(ClientVersion.V_1_12_2).build();
        sword.setDamageValue(27);
        sword.getOrCreateTag().setTag("owner", new NBTString("test-player"));
        ItemStack[] inventory = new ItemStack[36];
        for (int i = 0; i < inventory.length; i++) inventory[i] = ItemStack.EMPTY;
        inventory[4] = sword;
        PlayerData expected = new PlayerData("world_nether", 12.5, 66.0, -8.25,
                90.0f, -10.0f, 17.5f, 14, 3.5f, GameMode.CREATIVE,
                true, 4, inventory);

        storage.write(uuid, expected);
        Optional<PlayerData> result = storage.read(uuid);

        assertTrue(result.isPresent());
        PlayerData actual = result.get();
        assertEquals("world_nether", actual.worldName);
        assertEquals(12.5, actual.x);
        assertEquals(66.0, actual.y);
        assertEquals(-8.25, actual.z);
        assertEquals(GameMode.CREATIVE, actual.gameMode);
        assertTrue(actual.flying);
        assertEquals(4, actual.heldItemSlot);
        assertEquals(ItemTypes.DIAMOND_SWORD, actual.inventory[4].getType());
        assertEquals(27, actual.inventory[4].getDamageValue());
        assertEquals(new NBTString("test-player"), actual.inventory[4].getNBT().getTagOrNull("owner"));
    }

    @Test
    void absentPlayerHasNoState() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        assertFalse(storage.read(UUID.randomUUID()).isPresent());
    }

    @Test
    void quarantinesCorruptDataInsteadOfDeletingIt() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(storage.directory());
        Path file = storage.directory().resolve(uuid + ".dat");
        byte[] corrupt = new byte[]{1, 2, 3};
        Files.write(file, corrupt);

        assertFalse(storage.read(uuid).isPresent());
        assertFalse(Files.exists(file), "corrupt active player file should be moved out of the slot");

        Path quarantineDir = storage.directory().resolve("corrupt");
        assertTrue(Files.isDirectory(quarantineDir));
        try (java.util.stream.Stream<Path> stream = Files.list(quarantineDir)) {
            Path[] quarantined = stream.toArray(Path[]::new);
            assertEquals(1, quarantined.length, "corrupt file should be quarantined");
            assertArrayEquals(corrupt, Files.readAllBytes(quarantined[0]));
        }
    }

    @Test
    void transientReadFailureDoesNotQuarantineValidPlayerData() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        PlayerData valid = sampleData("world", 3.0, 64.0, -2.0);
        storage.write(uuid, valid);

        Path file = storage.directory().resolve(uuid + ".dat");
        assertTrue(Files.isRegularFile(file));
        byte[] before = Files.readAllBytes(file);

        assertTrue(file.toFile().setReadable(false, false), "test requires chmod support");
        try {
            if (Files.isReadable(file)) {
                // Environment ignores POSIX permissions (e.g. root); skip rather than give false confidence.
                return;
            }
            assertThrows(IOException.class, () -> storage.read(uuid),
                    "transient I/O should propagate, not be treated as corrupt data");
            assertTrue(Files.isRegularFile(file), "transient I/O must not quarantine/delete player data");
        } finally {
            assertTrue(file.toFile().setReadable(true, true));
        }

        assertFalse(Files.exists(storage.directory().resolve("corrupt")),
                "no corrupt quarantine should be created for transient I/O");
        Optional<PlayerData> reread = storage.read(uuid);
        assertTrue(reread.isPresent(), "player data should remain readable after transient failure clears");
        assertEquals("world", reread.get().worldName);
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void invalidNumericStateIsQuarantinedInsteadOfLoaded() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(storage.directory());
        Path file = storage.directory().resolve(uuid + ".dat");

        byte[] invalid;
        try (java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
             java.io.DataOutputStream output = new java.io.DataOutputStream(bytes)) {
            net.vibmc.inventory.InventoryCodec.writeHeader(output, 0x56495044); // "VIPD"
            net.vibmc.inventory.InventoryCodec.writeString(output, "world");
            output.writeDouble(Double.NaN); // x must be finite
            output.writeDouble(64.0);
            output.writeDouble(0.0);
            output.flush();
            invalid = bytes.toByteArray();
        }
        Files.write(file, invalid);

        assertFalse(storage.read(uuid).isPresent(), "non-finite coordinates must not be restored");
        assertFalse(Files.exists(file));
        try (java.util.stream.Stream<Path> stream = Files.list(storage.directory().resolve("corrupt"))) {
            Path[] quarantined = stream.toArray(Path[]::new);
            assertEquals(1, quarantined.length);
            assertArrayEquals(invalid, Files.readAllBytes(quarantined[0]));
        }
    }

    @Test
    void readDoesNotDiscardValidFileWrittenConcurrently() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(storage.directory());
        Path file = storage.directory().resolve(uuid + ".dat");
        Files.write(file, new byte[]{9, 9, 9});

        PlayerData valid = sampleData("world", 1.0, 64.0, 2.0);
        Object lock = lockFor(storage, uuid);

        CountDownLatch readerHoldingLock = new CountDownLatch(1);
        CountDownLatch writerMayProceed = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Optional<PlayerData>> readFuture = executor.submit(() -> {
                synchronized (lock) {
                    readerHoldingLock.countDown();
                    assertTrue(writerMayProceed.await(2, TimeUnit.SECONDS));
                    return storage.read(uuid);
                }
            });

            assertTrue(readerHoldingLock.await(2, TimeUnit.SECONDS));
            Future<?> writeFuture = executor.submit(() -> {
                try {
                    storage.write(uuid, valid);
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            });

            assertThrows(Exception.class, () -> writeFuture.get(150, TimeUnit.MILLISECONDS));
            writerMayProceed.countDown();

            assertFalse(readFuture.get(5, TimeUnit.SECONDS).isPresent());
            writeFuture.get(5, TimeUnit.SECONDS);
        } finally {
            writerMayProceed.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }

        Optional<PlayerData> reread = storage.read(uuid);
        assertTrue(reread.isPresent(), "concurrent valid write must survive corrupt-read quarantine path");
        assertEquals("world", reread.get().worldName);

        Path quarantineDir = storage.directory().resolve("corrupt");
        assertTrue(Files.isDirectory(quarantineDir));
        try (java.util.stream.Stream<Path> stream = Files.list(quarantineDir)) {
            assertEquals(1, stream.count(), "only the original corrupt bytes should be quarantined");
        }
    }

    @Test
    void writeIsAtomicAndSerializedPerUuid() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        int writes = 12;
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            CountDownLatch start = new CountDownLatch(1);
            @SuppressWarnings("unchecked")
            Future<Void>[] futures = new Future[writes];
            for (int i = 0; i < writes; i++) {
                final int index = i;
                futures[i] = executor.submit(() -> {
                    assertTrue(start.await(2, TimeUnit.SECONDS));
                    storage.write(uuid, sampleData("world-" + index, index, 64.0 + index, -index));
                    return null;
                });
            }
            start.countDown();
            for (Future<Void> future : futures) future.get(10, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }

        Optional<PlayerData> result = storage.read(uuid);
        assertTrue(result.isPresent());
        String world = result.get().worldName;
        assertTrue(world.startsWith("world-"));
        int index = Integer.parseInt(world.substring("world-".length()));
        assertEquals(index, (int) result.get().x);
        assertEquals(64.0 + index, result.get().y);
        assertEquals(-index, result.get().z);

        try (java.util.stream.Stream<Path> stream = Files.list(storage.directory())) {
            assertTrue(stream.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")),
                    "temporary write files must be cleaned up");
        }
    }

    @Test
    void writeRejectsInvalidStateBeforePersisting() throws Exception {
        PlayerDataStorage storage = new PlayerDataStorage(temporaryDirectory.resolve("playerdata"));
        UUID uuid = UUID.randomUUID();
        PlayerData valid = sampleData("world", 1.0, 64.0, 2.0);
        storage.write(uuid, valid);
        Path file = storage.directory().resolve(uuid + ".dat");
        byte[] before = Files.readAllBytes(file);

        ItemStack[] inventory = new ItemStack[36];
        for (int i = 0; i < inventory.length; i++) inventory[i] = ItemStack.EMPTY;
        PlayerData invalid = new PlayerData("world", Double.NaN, 64.0, 2.0, 0.0f, 0.0f, 20.0f, 20, 5.0f,
                GameMode.SURVIVAL, false, 0, inventory);

        assertThrows(IOException.class, () -> storage.write(uuid, invalid),
                "invalid state must be rejected before overwriting persisted data");
        assertArrayEquals(before, Files.readAllBytes(file),
                "existing valid player data must remain intact after rejected write");
        Optional<PlayerData> reread = storage.read(uuid);
        assertTrue(reread.isPresent());
        assertEquals(1.0, reread.get().x);
    }

    private static PlayerData sampleData(String world, double x, double y, double z) {
        ItemStack[] inventory = new ItemStack[36];
        for (int i = 0; i < inventory.length; i++) inventory[i] = ItemStack.EMPTY;
        return new PlayerData(world, x, y, z, 0.0f, 0.0f, 20.0f, 20, 5.0f,
                GameMode.SURVIVAL, false, 0, inventory);
    }

    private static Object lockFor(PlayerDataStorage storage, UUID uuid) throws Exception {
        java.lang.reflect.Field field = PlayerDataStorage.class.getDeclaredField("writeLocks");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.concurrent.ConcurrentHashMap<UUID, Object> locks =
                (java.util.concurrent.ConcurrentHashMap<UUID, Object>) field.get(storage);
        return locks.computeIfAbsent(uuid, ignored -> new Object());
    }
}
