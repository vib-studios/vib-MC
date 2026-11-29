package net.vibmc.player.storage;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import net.vibmc.inventory.InventoryCodec;
import net.vibmc.player.GameMode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Atomic player-data storage using the shared {@link InventoryCodec}.
 *
 * <p>There is one supported version. Unreadable or incompatible files are quarantined instead of
 * being silently deleted or coerced into the new model, preserving evidence while keeping the
 * active player slot clean.</p>
 */
public final class PlayerDataStorage {
    /** "VIPD" — vib player data. */
    private static final int MAGIC = 0x56495044;
    private static final int INVENTORY_SIZE = 36;
    private static final int ARMOR_SIZE = net.vibmc.inventory.Armor.SLOTS;
    private static final long MAX_FILE_BYTES = 8L << 20;
    private final Path directory;
    private final ConcurrentHashMap<UUID, Object> writeLocks = new ConcurrentHashMap<>();

    public PlayerDataStorage(Path directory) {
        this.directory = directory;
    }

    public Optional<PlayerData> read(UUID uuid) throws IOException {
        Path file = file(uuid);
        if (!Files.isRegularFile(file)) return Optional.empty();
        Object lock = writeLocks.computeIfAbsent(uuid, ignored -> new Object());
        synchronized (lock) {
            if (!Files.isRegularFile(file)) return Optional.empty();
            try {
                if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("oversized player-data file");
                try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                    if (!InventoryCodec.readHeader(input, MAGIC)) throw new IOException("unsupported player-data version");
                    String world = InventoryCodec.readString(input);
                    double x = readFiniteCoordinate(input.readDouble(), "x");
                    double y = readFiniteCoordinate(input.readDouble(), "y");
                    double z = readFiniteCoordinate(input.readDouble(), "z");
                    float yaw = readFiniteFloat(input.readFloat(), "yaw");
                    float pitch = readFiniteFloat(input.readFloat(), "pitch");
                    float health = readFiniteBoundedFloat(input.readFloat(), "health", 0.0f, 20.0f);
                    int food = input.readUnsignedByte();
                    float saturation = readFiniteBoundedFloat(input.readFloat(), "saturation", 0.0f, 20.0f);
                    GameMode mode = GameMode.byId(input.readUnsignedByte());
                    boolean flying = input.readBoolean();
                    int heldSlot = input.readUnsignedByte();
                    ItemStack[] inventory = InventoryCodec.readSlots(input, INVENTORY_SIZE);
                    ItemStack[] armor = InventoryCodec.readSlots(input, ARMOR_SIZE);
                    ItemStack offhand = InventoryCodec.readStack(input);
                    int air = input.readInt();
                    float exhaustion = input.readFloat();
                    if (air < 0 || air > 300 || !Float.isFinite(exhaustion) || exhaustion < 0.0f
                            || heldSlot > 8 || food > 20 || mode == null) {
                        throw new IOException("invalid player state");
                    }
                    if (input.read() != -1) throw new IOException("trailing bytes in player data");
                    return Optional.of(new PlayerData(world, x, y, z, yaw, pitch, health, food,
                            saturation, mode, flying, heldSlot, inventory, armor, offhand, air, exhaustion));
                }
            } catch (IOException | RuntimeException error) {
                if (isCorruptionReadFailure(error)) {
                    quarantineCorrupt(file, error);
                    return Optional.empty();
                }
                if (error instanceof IOException) throw (IOException) error;
                throw new IOException("failed to read player data " + uuid, error);
            }
        }
    }

    public void write(UUID uuid, PlayerData data) throws IOException {
        if (uuid == null) throw new IOException("player uuid is null");
        validateForWrite(data);
        Files.createDirectories(directory);
        Path target = file(uuid);
        Path temporary = Files.createTempFile(directory, uuid.toString() + "-", ".dat.tmp");
        Object lock = writeLocks.computeIfAbsent(uuid, ignored -> new Object());
        synchronized (lock) {
            try {
                try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                        Files.newOutputStream(temporary)))) {
                    InventoryCodec.writeHeader(output, MAGIC);
                    InventoryCodec.writeString(output, data.worldName);
                    output.writeDouble(data.x);
                    output.writeDouble(data.y);
                    output.writeDouble(data.z);
                    output.writeFloat(data.yaw);
                    output.writeFloat(data.pitch);
                    output.writeFloat(data.health);
                    output.writeByte(data.foodLevel);
                    output.writeFloat(data.foodSaturation);
                    output.writeByte(data.gameMode.getId());
                    output.writeBoolean(data.flying);
                    output.writeByte(data.heldItemSlot);
                    InventoryCodec.writeSlots(output, pad(data.inventory, INVENTORY_SIZE));
                    InventoryCodec.writeSlots(output, pad(data.armor, ARMOR_SIZE));
                    InventoryCodec.writeStack(output, data.offhand);
                    output.writeInt(data.airSupply);
                    output.writeFloat(data.exhaustion);
                }
                try {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    private static void validateForWrite(PlayerData data) throws IOException {
        if (data == null) throw new IOException("player data is null");
        if (data.worldName == null) throw new IOException("invalid world name");
        readFiniteCoordinate(data.x, "x");
        readFiniteCoordinate(data.y, "y");
        readFiniteCoordinate(data.z, "z");
        readFiniteFloat(data.yaw, "yaw");
        readFiniteFloat(data.pitch, "pitch");
        readFiniteBoundedFloat(data.health, "health", 0.0f, 20.0f);
        if (data.foodLevel < 0 || data.foodLevel > 20) throw new IOException("invalid food level " + data.foodLevel);
        readFiniteBoundedFloat(data.foodSaturation, "saturation", 0.0f, 20.0f);
        if (data.gameMode == null) throw new IOException("invalid game mode");
        if (data.heldItemSlot < 0 || data.heldItemSlot > 8) throw new IOException("invalid held slot " + data.heldItemSlot);
        if (data.airSupply < 0 || data.airSupply > 300) throw new IOException("invalid air supply " + data.airSupply);
        if (!Float.isFinite(data.exhaustion) || data.exhaustion < 0.0f) {
            throw new IOException("invalid exhaustion " + data.exhaustion);
        }
    }

    public Path directory() {
        return directory;
    }

    Object writeLock(UUID uuid) {
        return writeLocks.get(uuid);
    }

    private Path file(UUID uuid) {
        return directory.resolve(uuid.toString() + ".dat");
    }

    private static ItemStack[] pad(ItemStack[] source, int size) {
        ItemStack[] result = new ItemStack[size];
        Arrays.fill(result, ItemStack.EMPTY);
        if (source != null) System.arraycopy(source, 0, result, 0, Math.min(source.length, size));
        return result;
    }

    private static double readFiniteCoordinate(double value, String label) throws IOException {
        if (!Double.isFinite(value) || Math.abs(value) > 30_000_000) {
            throw new IOException("invalid " + label + " " + value);
        }
        return value;
    }

    private static float readFiniteFloat(float value, String label) throws IOException {
        if (!Float.isFinite(value)) throw new IOException("invalid " + label + " " + value);
        return value;
    }

    private static float readFiniteBoundedFloat(float value, String label, float min, float max)
            throws IOException {
        if (!Float.isFinite(value) || value < min || value > max) {
            throw new IOException("invalid " + label + " " + value);
        }
        return value;
    }

    private static boolean isCorruptionReadFailure(Throwable error) {
        if (error instanceof java.io.EOFException
                || error instanceof java.util.zip.ZipException
                || error instanceof java.nio.charset.MalformedInputException
                || error instanceof java.io.UTFDataFormatException) {
            return true;
        }
        String message = error == null ? null : error.getMessage();
        if (message == null) return false;
        return message.contains("unsupported player-data version")
                || message.contains("oversized player-data file")
                || message.contains("invalid player state")
                || message.contains("invalid x ")
                || message.contains("invalid y ")
                || message.contains("invalid z ")
                || message.contains("invalid yaw ")
                || message.contains("invalid pitch ")
                || message.contains("invalid health ")
                || message.contains("invalid saturation ")
                || message.contains("trailing bytes in player data");
    }

    void quarantineCorrupt(Path file, Exception reason) {
        try {
            if (!Files.isRegularFile(file)) return;
            Path quarantineDir = directory.resolve("corrupt");
            Files.createDirectories(quarantineDir);
            String base = file.getFileName().toString() + "." + System.currentTimeMillis() + ".corrupt";
            Path target = quarantineDir.resolve(base);
            for (int suffix = 1; Files.exists(target); suffix++) {
                target = quarantineDir.resolve(base + "." + suffix);
            }
            try {
                Files.move(file, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(file, target);
            } catch (IOException ignored) {
                try {
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                    Files.deleteIfExists(file);
                } catch (IOException ignoredAgain) {
                    // Preserve the original file if quarantine fails; deleting good data is worse.
                }
            }
        } catch (Exception ignored) {
            // Best-effort quarantine: never let recovery escalate a bad read.
        }
    }
}
