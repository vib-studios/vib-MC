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

/**
 * Atomic player-data storage using the shared {@link InventoryCodec}.
 *
 * <p>There is one supported version. Old or damaged files are deleted instead of being coerced
 * into the new model: the server owns its data and an inconsistent inventory is worse than an
 * empty one.</p>
 */
public final class PlayerDataStorage {
    /** "VIPD" — vib player data. */
    private static final int MAGIC = 0x56495044;
    private static final int INVENTORY_SIZE = 36;
    private static final int ARMOR_SIZE = net.vibmc.inventory.Armor.SLOTS;
    private static final long MAX_FILE_BYTES = 8L << 20;
    private final Path directory;

    public PlayerDataStorage(Path directory) {
        this.directory = directory;
    }

    public Optional<PlayerData> read(UUID uuid) throws IOException {
        Path file = file(uuid);
        if (!Files.isRegularFile(file)) return Optional.empty();
        try {
            if (Files.size(file) > MAX_FILE_BYTES) throw new IOException("oversized player-data file");
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                if (!InventoryCodec.readHeader(input, MAGIC)) throw new IOException("unsupported player-data version");
                String world = InventoryCodec.readString(input);
                double x = input.readDouble(), y = input.readDouble(), z = input.readDouble();
                float yaw = input.readFloat(), pitch = input.readFloat(), health = input.readFloat();
                int food = input.readUnsignedByte();
                float saturation = input.readFloat();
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
            discard(file, error);
            return Optional.empty();
        }
    }

    public void write(UUID uuid, PlayerData data) throws IOException {
        Files.createDirectories(directory);
        Path target = file(uuid);
        Path temporary = directory.resolve(uuid.toString() + ".dat.tmp");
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

    public Path directory() {
        return directory;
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

    private static void discard(Path file, Exception reason) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // A file we cannot delete will simply be discarded again on the next read.
        }
    }
}
