package net.vibmc.world.storage;
import net.vibmc.world.Blocks;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import net.vibmc.entity.Entity;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.entity.mob.Mob;
import net.vibmc.entity.mob.MobType;
import net.vibmc.inventory.InventoryCodec;
import net.vibmc.world.World;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * On-disk layout for a world.
 *
 * <pre>
 * &lt;level-name&gt;/
 *   level.dat              seed, elapsed time, time of day, weather
 *   containers.dat         chest and furnace contents
 *   entities.dat           mobs and dropped items
 *   region/
 *     r.&lt;x&gt;.&lt;z&gt;.chunk     gzipped block data for one chunk
 * </pre>
 *
 * WorldChunk payloads are PacketEvents wrapped-state global IDs, so a saved chunk restores
 * exactly what was in memory rather than being re-derived from the seed. Writes go to
 * a temporary file and are then moved into place, so an interrupted save cannot leave
 * a half-written chunk behind.
 */
public class WorldStorage {
    private static final int LEVEL_MAGIC = 0x56424C56;  // "VBLV"
    private static final int LEVEL_VERSION_BASE = 2;
    private static final int CONTAINER_MAGIC = 0x56424354;  // "VBCT"
    private static final int CONTAINER_VERSION_LEGACY = 1;
    /** Version 2 is the shared InventoryCodec layout: chests, furnaces and workbenches. */
    private static final int CONTAINER_VERSION = 2;
    private static final int ENTITY_MAGIC = 0x5642454E;  // "VBEN"
    /** Version 2 uses the shared InventoryCodec stack format for dropped items. */
    private static final int ENTITY_VERSION = 2;
    private static final byte MOB_ENTITY = 1;
    private static final byte ITEM_ENTITY = 2;
    /** Guards against a corrupt file claiming an absurd number of containers. */
    private static final int MAX_CONTAINERS = 1 << 16;
    private static final int MAX_CONTAINER_SLOTS = 256;
    private static final int MAX_ENTITIES = 1 << 16;
    private static final int MAX_MOB_TYPE_BYTES = 64;
    private static final int MAX_ITEM_AGE = 6000;
    private static final int MAX_FUSE_TICKS = 30;
    private static final int CHUNK_MAGIC = 0x5642434B;  // "VBCK"
    /** Version 3 stores states in the latest PacketEvents registry, 0..255. Version 4 stores -64..319. */
    private static final int FORMAT_VERSION = 4;
    private static final int CHUNK_VERSION_BASE = 2;
    private static final int CHUNK_VERSION_LEGACY_256 = 3;

    /** 16 x 16 x 384, matching WorldChunk's block array for -64..319. */
    private static final int BLOCKS_PER_CHUNK = 16 * 16 * 384;
    private static final int LEGACY_BLOCKS_PER_CHUNK = 16 * 16 * 256;
    private static final int MAX_BLOCKS_PER_CHUNK = BLOCKS_PER_CHUNK;
    private static final long MAX_CHUNK_FILE_BYTES = 12L << 20;
    private static final long MAX_CONTAINER_FILE_BYTES = 16L << 20;
    private static final long MAX_ENTITY_FILE_BYTES = 16L << 20;
    private static final long MAX_LEVEL_FILE_BYTES = 256 * 1024;
    private static final int MAX_WEATHER_BYTES = 64;

    private final Path worldDir;
    private final Path regionDir;
    private final Path levelFile;

    public WorldStorage(String levelName) {
        this.worldDir = Paths.get(levelName);
        this.regionDir = worldDir.resolve("region");
        this.levelFile = worldDir.resolve("level.dat");
    }

    /** Creates the world and region directories if they do not exist yet. */
    public void prepare() throws IOException {
        Files.createDirectories(regionDir);
    }

    public Path worldDir() {
        return worldDir;
    }

    public boolean hasLevelData() {
        return Files.isRegularFile(levelFile);
    }

    public LevelData readLevel() throws IOException {
        if (Files.size(levelFile) > MAX_LEVEL_FILE_BYTES) {
            throw new IOException("level.dat exceeds size limit");
        }
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(levelFile)))) {
            return readLevel(in);
        }
    }

    static LevelData readLevel(DataInputStream in) throws IOException {
        try {
            int magic = in.readInt();
            if (magic != LEVEL_MAGIC) {
                throw new IOException("not a vib-MC level.dat (magic " + Integer.toHexString(magic) + ")");
            }
            int version = in.readInt();
            if (version != FORMAT_VERSION && version != CHUNK_VERSION_LEGACY_256
                    && version != LEVEL_VERSION_BASE) {
                throw new IOException("unsupported level.dat version " + version);
            }
            long seed = in.readLong();
            long worldTime = in.readLong();
            long timeOfDay = in.readLong();
            String weather = readBoundedString(in, MAX_WEATHER_BYTES, "weather");
            // Reject unexpected trailing data. Any real I/O error here must propagate -
            // swallowing it would accept corrupted level data.
            if (in.read() != -1) {
                throw new IOException("unexpected trailing data in level.dat");
            }
            return new LevelData(seed, worldTime, timeOfDay, weather);
        } catch (RuntimeException e) {
            throw new IOException("failed to read level.dat", e);
        }
    }

    public void writeLevel(LevelData level) throws IOException {
        prepare();
        Path tmp = null;
        try {
            tmp = Files.createTempFile(worldDir, "level.dat-", ".tmp");
            try (DataOutputStream out = new DataOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(tmp)))) {
                out.writeInt(LEVEL_MAGIC);
                out.writeInt(FORMAT_VERSION);
                out.writeLong(level.seed());
                out.writeLong(level.worldTime());
                out.writeLong(level.timeOfDay());
                writeBoundedString(out, level.weather(), MAX_WEATHER_BYTES, "weather");
            }
            beforeMove(tmp, levelFile);
            moveIntoPlace(tmp, levelFile);
        } finally {
            if (tmp != null) Files.deleteIfExists(tmp);
        }
    }

    /**
     * Moves a corrupt/unreadable level.dat aside so the operator can inspect it.
     * The file is never deleted; startup should fail after quarantining so a new
     * seed is not silently generated over an existing world.
     */
    public Path quarantineCorruptLevelData() throws IOException {
        if (!Files.exists(levelFile)) {
            throw new IOException("level.dat is missing: " + levelFile);
        }
        Path quarantineDir = worldDir.resolve("corrupt");
        Files.createDirectories(quarantineDir);
        String base = "level.dat." + System.currentTimeMillis() + ".corrupt";
        Path target = quarantineDir.resolve(base);
        for (int suffix = 1; Files.exists(target); suffix++) {
            target = quarantineDir.resolve(base + "." + suffix);
        }
        try {
            Files.move(levelFile, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(levelFile, target);
        }
        return target;
    }

    /**
     * Chests, furnaces and crafting tables, keyed by packed block position. Chunk files hold
     * block states only, so each block entity's contents live here instead.
     */
    public void writeContainers(net.vibmc.world.BlockEntities entities) throws IOException {
        prepare();
        java.util.Map<Long, net.vibmc.inventory.Inventory> chests = entities.all();
        java.util.Map<Long, net.vibmc.world.Furnace> furnaces = entities.allFurnaces();
        java.util.Map<Long, net.vibmc.crafting.CraftingGrid> tables = entities.allCraftingTables();
        Path target = worldDir.resolve("containers.dat");
        if (chests.isEmpty() && furnaces.isEmpty() && tables.isEmpty()) {
            if (Files.exists(target)) {
                writeContainerSnapshot(target, java.util.Collections.<Long, net.vibmc.inventory.Inventory>emptyMap(),
                        java.util.Collections.<Long, net.vibmc.world.Furnace>emptyMap(),
                        java.util.Collections.<Long, net.vibmc.crafting.CraftingGrid>emptyMap());
            }
            return;
        }
        writeContainerSnapshot(target, chests, furnaces, tables);
    }

    private void writeContainerSnapshot(Path target,
                                        java.util.Map<Long, net.vibmc.inventory.Inventory> chests,
                                        java.util.Map<Long, net.vibmc.world.Furnace> furnaces,
                                        java.util.Map<Long, net.vibmc.crafting.CraftingGrid> tables)
            throws IOException {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(worldDir, "containers.dat-", ".tmp");
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                    new GZIPOutputStream(Files.newOutputStream(temporary))))) {
                output.writeInt(CONTAINER_MAGIC);
                output.writeInt(CONTAINER_VERSION);
                output.writeInt(chests.size());
                for (java.util.Map.Entry<Long, net.vibmc.inventory.Inventory> entry : chests.entrySet()) {
                    output.writeLong(entry.getKey());
                    InventoryCodec.writeSlots(output, entry.getValue().getSlots());
                }
                output.writeInt(furnaces.size());
                for (java.util.Map.Entry<Long, net.vibmc.world.Furnace> entry : furnaces.entrySet()) {
                    net.vibmc.world.Furnace furnace = entry.getValue();
                    output.writeLong(entry.getKey());
                    InventoryCodec.writeSlots(output, furnace.slots().getSlots());
                    output.writeInt(furnace.burnTime());
                    output.writeInt(furnace.burnTimeTotal());
                    output.writeInt(furnace.cookTime());
                }
                output.writeInt(tables.size());
                for (java.util.Map.Entry<Long, net.vibmc.crafting.CraftingGrid> entry : tables.entrySet()) {
                    output.writeLong(entry.getKey());
                    InventoryCodec.writeSlots(output, gridSlots(entry.getValue()));
                }
            }
            beforeMove(temporary, target);
            moveIntoPlace(temporary, target);
        } finally {
            if (temporary != null) Files.deleteIfExists(temporary);
        }
    }

    public void readContainers(net.vibmc.world.BlockEntities entities) throws IOException {
        Path source = worldDir.resolve("containers.dat");
        if (!Files.isRegularFile(source)) return;
        if (Files.size(source) > MAX_CONTAINER_FILE_BYTES) {
            IOException ex = new IOException("containers.dat exceeds size limit");
            quarantineCorruptContainerFile(source, ex);
            throw ex;
        }
        ParsedContainers parsed;
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(source))))) {
            parsed = parseContainers(input);
        } catch (IOException | RuntimeException error) {
            if (isCorruptionReadFailure(error)) {
                IOException ex = error instanceof IOException
                        ? (IOException) error
                        : new IOException("failed to read containers.dat", error);
                quarantineCorruptContainerFile(source, ex);
                throw ex;
            }
            if (error instanceof IOException) throw (IOException) error;
            throw new IOException("failed to read containers.dat", error);
        }
        try {
            applyContainers(entities, parsed);
        } catch (RuntimeException error) {
            throw new IOException("failed to apply containers.dat", error);
        }
    }

    private ParsedContainers parseContainers(DataInputStream input) throws IOException {
        int magic = input.readInt();
        int version = input.readInt();
        if (magic != CONTAINER_MAGIC) throw new IOException("unsupported container version");
        if (version == CONTAINER_VERSION_LEGACY) return parseLegacyContainers(input);
        if (version != CONTAINER_VERSION) {
            throw new IOException("unsupported container version " + version);
        }
        ParsedContainers parsed = new ParsedContainers();
        int chestCount = readCount(input, MAX_CONTAINERS, "container");
        for (int index = 0; index < chestCount; index++) {
            long position = input.readLong();
            ItemStack[] slots = InventoryCodec.readSlots(input);
            if (slots.length < 1 || slots.length > MAX_CONTAINER_SLOTS) {
                throw new IOException("invalid container slot count " + slots.length);
            }
            parsed.chests.add(new ParsedChest(position, slots));
        }
        int furnaceCount = readCount(input, MAX_CONTAINERS, "furnace");
        for (int index = 0; index < furnaceCount; index++) {
            long position = input.readLong();
            ItemStack[] slots = InventoryCodec.readSlots(input);
            if (slots.length != 3) {
                throw new IOException("invalid container slot count " + slots.length);
            }
            int burnTime = input.readInt();
            int burnTimeTotal = input.readInt();
            int cookTime = input.readInt();
            if (burnTime < 0 || burnTimeTotal < 0 || cookTime < 0) {
                throw new IOException("invalid furnace times");
            }
            parsed.furnaces.add(new ParsedFurnace(position, slots, burnTime, burnTimeTotal, cookTime));
        }
        int tableCount = readCount(input, MAX_CONTAINERS, "crafting table");
        for (int index = 0; index < tableCount; index++) {
            long position = input.readLong();
            ItemStack[] slots = InventoryCodec.readSlots(input);
            if (slots.length != 9) {
                throw new IOException("invalid container slot count " + slots.length);
            }
            parsed.tables.add(new ParsedTable(position, slots));
        }
        if (input.read() != -1) throw new IOException("trailing bytes in container data");
        return parsed;
    }

    private ParsedContainers parseLegacyContainers(DataInputStream input) throws IOException {
        ParsedContainers parsed = new ParsedContainers();
        int chestCount = readCount(input, MAX_CONTAINERS, "container");
        for (int index = 0; index < chestCount; index++) {
            long position = input.readLong();
            ItemStack[] slots = readLegacySlots(input);
            if (slots.length < 1) throw new IOException("invalid container slot count " + slots.length);
            parsed.chests.add(new ParsedChest(position, slots));
        }
        int furnaceCount = readCount(input, MAX_CONTAINERS, "furnace");
        for (int index = 0; index < furnaceCount; index++) {
            long position = input.readLong();
            ItemStack[] slots = readLegacySlots(input);
            if (slots.length != 3) throw new IOException("invalid container slot count " + slots.length);
            int burnTime = input.readInt();
            int burnTimeTotal = input.readInt();
            int cookTime = input.readInt();
            if (burnTime < 0 || burnTimeTotal < 0 || cookTime < 0) {
                throw new IOException("invalid furnace times");
            }
            parsed.furnaces.add(new ParsedFurnace(position, slots, burnTime, burnTimeTotal, cookTime));
        }
        if (input.read() != -1) throw new IOException("trailing bytes in container data");
        return parsed;
    }

    private static ItemStack[] readLegacySlots(DataInputStream input) throws IOException {
        int count = readCount(input, MAX_CONTAINER_SLOTS, "container slot");
        ItemStack[] slots = new ItemStack[count];
        for (int index = 0; index < count; index++) slots[index] = InventoryCodec.readLegacyStack(input);
        return slots;
    }

    private static void applyContainers(net.vibmc.world.BlockEntities entities, ParsedContainers parsed) {
        java.util.Map<Long, net.vibmc.inventory.Inventory> chests = new java.util.HashMap<>(parsed.chests.size());
        for (ParsedChest chestData : parsed.chests) {
            net.vibmc.inventory.Inventory chest = new net.vibmc.inventory.Inventory(
                    "Chest", Math.max(1, chestData.slots.length));
            chest.load(chestData.slots);
            chests.put(chestData.position, chest);
        }

        java.util.Map<Long, net.vibmc.world.Furnace> furnaces = new java.util.HashMap<>(parsed.furnaces.size());
        for (ParsedFurnace furnaceData : parsed.furnaces) {
            net.vibmc.world.Furnace furnace = new net.vibmc.world.Furnace();
            furnace.slots().load(furnaceData.slots);
            furnace.restoreState(furnaceData.burnTime, furnaceData.burnTimeTotal, furnaceData.cookTime);
            furnaces.put(furnaceData.position, furnace);
        }

        java.util.Map<Long, net.vibmc.crafting.CraftingGrid> tables = new java.util.HashMap<>(parsed.tables.size());
        for (ParsedTable tableData : parsed.tables) {
            net.vibmc.crafting.CraftingGrid grid = new net.vibmc.crafting.CraftingGrid(3);
            for (int slot = 0; slot < tableData.slots.length && slot < grid.size(); slot++) {
                grid.setSlot(slot, tableData.slots[slot]);
            }
            tables.put(tableData.position, grid);
        }

        java.util.Map<Long, net.vibmc.inventory.Inventory> chestBackup = new java.util.HashMap<>(entities.all());
        java.util.Map<Long, net.vibmc.world.Furnace> furnaceBackup = new java.util.HashMap<>(entities.allFurnaces());
        java.util.Map<Long, net.vibmc.crafting.CraftingGrid> tableBackup = new java.util.HashMap<>(entities.allCraftingTables());
        try {
            replaceAll(entities.all(), chests);
            replaceAll(entities.allFurnaces(), furnaces);
            replaceAll(entities.allCraftingTables(), tables);
        } catch (RuntimeException error) {
            restoreAll(entities.all(), chestBackup);
            restoreAll(entities.allFurnaces(), furnaceBackup);
            restoreAll(entities.allCraftingTables(), tableBackup);
            throw error;
        }
    }

    private static <V> void replaceAll(java.util.Map<Long, V> live, java.util.Map<Long, V> parsed) {
        live.putAll(parsed);
        live.keySet().removeIf(key -> !parsed.containsKey(key));
    }

    private static <V> void restoreAll(java.util.Map<Long, V> live, java.util.Map<Long, V> backup) {
        live.clear();
        live.putAll(backup);
    }

    private void quarantineCorruptContainerFile(Path path, Exception cause) {
        quarantineCorruptWorldFile(path, cause, "container");
    }

    private void quarantineCorruptEntityFile(Path path, Exception cause) {
        quarantineCorruptWorldFile(path, cause, "entity");
    }

    private void quarantineCorruptWorldFile(Path path, Exception cause, String label) {
        try {
            if (!Files.isRegularFile(path)) return;
            Path quarantineDir = worldDir.resolve("corrupt");
            Files.createDirectories(quarantineDir);
            String name = path.getFileName().toString();
            String timestamp = String.valueOf(System.currentTimeMillis());
            Path target = quarantineDir.resolve(name + "." + timestamp + ".corrupt");
            try {
                Files.move(path, target);
            } catch (Exception ex) {
                try {
                    Files.copy(path, target);
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                }
            }
            net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
            String message = cause == null ? "unknown error" : cause.getMessage();
            if (server != null && server.getLogger() != null) {
                server.getLogger().warn("Quarantined corrupt %s file %s to %s: %s", label, path, target, message);
            } else {
                System.err.println("Quarantined corrupt " + label + " file " + path + " to " + target + ": " + message);
            }
        } catch (Exception ignored) {
        }
    }

    private static final class ParsedContainers {
        final List<ParsedChest> chests = new ArrayList<>();
        final List<ParsedFurnace> furnaces = new ArrayList<>();
        final List<ParsedTable> tables = new ArrayList<>();
    }

    private static final class ParsedChest {
        final long position;
        final ItemStack[] slots;

        ParsedChest(long position, ItemStack[] slots) {
            this.position = position;
            this.slots = slots;
        }
    }

    private static final class ParsedFurnace {
        final long position;
        final ItemStack[] slots;
        final int burnTime;
        final int burnTimeTotal;
        final int cookTime;

        ParsedFurnace(long position, ItemStack[] slots, int burnTime, int burnTimeTotal, int cookTime) {
            this.position = position;
            this.slots = slots;
            this.burnTime = burnTime;
            this.burnTimeTotal = burnTimeTotal;
            this.cookTime = cookTime;
        }
    }

    private static final class ParsedTable {
        final long position;
        final ItemStack[] slots;

        ParsedTable(long position, ItemStack[] slots) {
            this.position = position;
            this.slots = slots;
        }
    }

    private static ItemStack[] gridSlots(net.vibmc.crafting.CraftingGrid grid) {
        ItemStack[] slots = new ItemStack[grid.size()];
        for (int slot = 0; slot < slots.length; slot++) slots[slot] = grid.getSlot(slot);
        return slots;
    }

    /**
     * Mobs and dropped items, keyed by no block position: their authoritative position is in the
     * snapshot itself. Players, projectiles, and dead entities are deliberately not saved here.
     */
    public int writeEntities(Collection<Entity> entities) throws IOException {
        prepare();
        List<Entity> saved = new ArrayList<>();
        if (entities != null) {
            for (Entity entity : entities) {
                if (entity != null && entity.isAlive()
                        && (entity instanceof Mob || entity instanceof ItemEntity)) {
                    saved.add(entity);
                    if (saved.size() > MAX_ENTITIES) {
                        throw new IOException("too many entities to save: " + saved.size());
                    }
                }
            }
        }
        Path target = worldDir.resolve("entities.dat");
        if (saved.isEmpty()) {
            if (Files.exists(target)) writeEmptyEntitySnapshot(target);
            return 0;
        }
        Path temporary = null;
        try {
            temporary = Files.createTempFile(worldDir, "entities.dat-", ".tmp");
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                    new GZIPOutputStream(Files.newOutputStream(temporary))))) {
                output.writeInt(ENTITY_MAGIC);
                output.writeInt(ENTITY_VERSION);
                output.writeInt(saved.size());
                for (Entity entity : saved) {
                    writePositionRotation(output, entity);
                    if (entity instanceof Mob) {
                        Mob mob = (Mob) entity;
                        output.writeByte(MOB_ENTITY);
                        writeBoundedString(output, mob.type().name(), MAX_MOB_TYPE_BYTES, "mob type");
                        output.writeFloat(mob.getHealth());
                        output.writeBoolean(mob.isOnGround());
                        output.writeBoolean(mob.isOnFire());
                        output.writeInt(mob.fuseTicks());
                        output.writeDouble(mob.homeX());
                        output.writeDouble(mob.homeY());
                        output.writeDouble(mob.homeZ());
                        output.writeBoolean(mob.isProvoked());
                    } else {
                        ItemEntity item = (ItemEntity) entity;
                        output.writeByte(ITEM_ENTITY);
                        InventoryCodec.writeStack(output, item.stack());
                        output.writeBoolean(item.owner() != null);
                        if (item.owner() != null) writeUuid(output, item.owner());
                        output.writeInt(item.age());
                    }
                }
            }
            beforeMove(temporary, target);
            moveIntoPlace(temporary, target);
        } finally {
            if (temporary != null) Files.deleteIfExists(temporary);
        }
        return saved.size();
    }

    private void writeEmptyEntitySnapshot(Path target) throws IOException {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(worldDir, "entities.dat-", ".tmp");
            try (DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                    new GZIPOutputStream(Files.newOutputStream(temporary))))) {
                output.writeInt(ENTITY_MAGIC);
                output.writeInt(ENTITY_VERSION);
                output.writeInt(0);
            }
            beforeMove(temporary, target);
            moveIntoPlace(temporary, target);
        } finally {
            if (temporary != null) Files.deleteIfExists(temporary);
        }
    }

    /** Rebuilds saved entities against a world. The caller registers them with the mob manager. */
    public List<Entity> readEntities(World world) throws IOException {
        Path source = worldDir.resolve("entities.dat");
        if (!Files.isRegularFile(source)) return new ArrayList<>();
        if (Files.size(source) > MAX_ENTITY_FILE_BYTES) {
            IOException ex = new IOException("entities.dat exceeds size limit");
            quarantineCorruptEntityFile(source, ex);
            throw ex;
        }
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(Files.newInputStream(source))))) {
            if (input.readInt() != ENTITY_MAGIC) throw new IOException("invalid entity magic");
            int version = input.readInt();
            if (version != ENTITY_VERSION) throw new IOException("unsupported entity version " + version);
            int count = readCount(input, MAX_ENTITIES, "entity");
            List<Entity> restored = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                double x = readFiniteDouble(input, "entity x");
                double y = readFiniteDouble(input, "entity y");
                double z = readFiniteDouble(input, "entity z");
                float yaw = readFiniteFloat(input, "entity yaw");
                float pitch = readFiniteFloat(input, "entity pitch");
                byte kind = input.readByte();
                if (kind == MOB_ENTITY) {
                    String typeName = readBoundedString(input, MAX_MOB_TYPE_BYTES, "mob type");
                    MobType type = MobType.byName(typeName);
                    if (type == null) throw new IOException("unknown mob type " + typeName);
                    float health = readFiniteFloat(input, "mob health");
                    boolean onGround = input.readBoolean();
                    boolean onFire = input.readBoolean();
                    int fuse = input.readInt();
                    if (fuse < -1 || fuse > MAX_FUSE_TICKS) {
                        throw new IOException("invalid creeper fuse " + fuse);
                    }
                    double homeX = readFiniteDouble(input, "mob home x");
                    double homeY = readFiniteDouble(input, "mob home y");
                    double homeZ = readFiniteDouble(input, "mob home z");
                    boolean provoked = input.readBoolean();
                    Mob mob = new Mob(world, type, x, y, z);
                    mob.setRotation(yaw, pitch);
                    mob.restoreState(health, onGround, onFire, fuse, homeX, homeY, homeZ, provoked);
                    restored.add(mob);
                } else if (kind == ITEM_ENTITY) {
                    ItemStack stack = InventoryCodec.readStack(input);
                    UUID owner = input.readBoolean() ? readUuid(input) : null;
                    int age = readCount(input, MAX_ITEM_AGE, "item age");
                    ItemEntity item = new ItemEntity(world, stack, x, y, z, owner);
                    item.restoreAge(age);
                    restored.add(item);
                } else {
                    throw new IOException("unknown entity kind " + kind);
                }
            }
            if (input.read() != -1) throw new IOException("trailing bytes in entity data");
            return restored;
        } catch (IOException | RuntimeException e) {
            if (isCorruptionReadFailure(e)) {
                quarantineCorruptEntityFile(source, e);
            }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("failed to read entities.dat", e);
        }
    }

    private static void writePositionRotation(DataOutputStream output, Entity entity) throws IOException {
        output.writeDouble(entity.getX());
        output.writeDouble(entity.getY());
        output.writeDouble(entity.getZ());
        output.writeFloat(entity.getYaw());
        output.writeFloat(entity.getPitch());
    }

    private static void writeUuid(DataOutputStream output, UUID uuid) throws IOException {
        output.writeLong(uuid.getMostSignificantBits());
        output.writeLong(uuid.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static double readFiniteDouble(DataInputStream input, String label) throws IOException {
        double value = input.readDouble();
        if (!Double.isFinite(value) || Math.abs(value) > 30_000_000) {
            throw new IOException("invalid " + label + " " + value);
        }
        return value;
    }

    private static float readFiniteFloat(DataInputStream input, String label) throws IOException {
        float value = input.readFloat();
        if (!Float.isFinite(value)) throw new IOException("invalid " + label + " " + value);
        return value;
    }

    private static int readCount(DataInputStream input, int limit, String label) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > limit) throw new IOException("invalid " + label + " count " + count);
        return count;
    }

    static boolean isCorruptionReadFailure(Throwable error) {
        if (error instanceof java.io.EOFException
                || error instanceof java.util.zip.ZipException
                || error instanceof java.nio.charset.MalformedInputException
                || error instanceof java.io.UTFDataFormatException) {
            return true;
        }
        String message = error.getMessage();
        if (message == null) return false;
        return message.contains("not a vib-MC level.dat")
                || message.contains("unsupported level.dat version")
                || message.contains("unexpected trailing data")
                || message.contains("bad chunk magic")
                || message.contains("unsupported chunk version")
                || message.contains("chunk claims to be")
                || message.contains("invalid block state id")
                || message.contains("invalid entity magic")
                || message.contains("unsupported entity version")
                || message.contains("unknown mob type")
                || message.contains("unknown entity kind")
                || message.contains("invalid creeper fuse")
                || message.contains("invalid entity ")
                || message.contains("invalid mob ")
                || message.contains("invalid item age count")
                || message.contains("trailing bytes in")
                || message.contains("unsupported container version")
                || message.contains("invalid container slot count")
                || message.contains("invalid furnace times")
                || message.contains("invalid container count")
                || message.contains("invalid furnace count")
                || message.contains("invalid crafting table count")
                || message.contains("unknown item type")
                || message.contains("invalid item amount")
                || message.contains("invalid item NBT length")
                || message.contains("size limit")
                || message.contains("is too long");
    }

    private void move(Path temporary, Path target) throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public boolean hasChunk(int chunkX, int chunkZ) {
        return Files.isRegularFile(chunkPath(chunkX, chunkZ));
    }

    /**
     * Reads a stored chunk's block array, or returns {@code null} if the chunk has
     * never been saved. A corrupt or truncated file is reported as an IOException so
     * the caller can fall back to generating fresh terrain. Transient I/O failures are
     * propagated without quarantining the source file.
     */
    public com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] readChunk(int chunkX, int chunkZ) throws IOException {
        Path path = chunkPath(chunkX, chunkZ);
        if (!Files.isRegularFile(path)) {
            return null;
        }
        if (Files.size(path) > MAX_CHUNK_FILE_BYTES) {
            IOException ex = new IOException("chunk file exceeds size limit");
            quarantineCorruptChunk(path, chunkX, chunkZ, ex);
            throw ex;
        }
        try (InputStream raw = Files.newInputStream(path);
             DataInputStream in = new DataInputStream(
                     new BufferedInputStream(new GZIPInputStream(raw)))) {
            int magic = in.readInt();
            if (magic != CHUNK_MAGIC) {
                IOException ex = new IOException("bad chunk magic " + Integer.toHexString(magic));
                quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                throw ex;
            }
            int version = in.readInt();
            boolean legacy256 = version == CHUNK_VERSION_LEGACY_256 || version == CHUNK_VERSION_BASE;
            if (version != FORMAT_VERSION && !legacy256) {
                IOException ex = new IOException("unsupported chunk version " + version);
                quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                throw ex;
            }
            int storedX = in.readInt();
            int storedZ = in.readInt();
            if (storedX != chunkX || storedZ != chunkZ) {
                IOException ex = new IOException("chunk claims to be " + storedX + "," + storedZ
                        + " but was stored as " + chunkX + "," + chunkZ);
                quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                throw ex;
            }
            int storedCount;
            if (legacy256) {
                storedCount = LEGACY_BLOCKS_PER_CHUNK;
            } else {
                storedCount = in.readInt();
                if (storedCount <= 0 || storedCount > MAX_BLOCKS_PER_CHUNK || storedCount % (16 * 16) != 0) {
                    IOException ex = new IOException("invalid chunk block count " + storedCount);
                    quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                    throw ex;
                }
            }
            com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] blocks =
                    new com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[BLOCKS_PER_CHUNK];
            java.util.Arrays.fill(blocks, Blocks.state("air"));
            com.github.retrooper.packetevents.protocol.player.ClientVersion storageVersion =
                    net.vibmc.network.packetevents.PacketEventsStateMappings.STATE_VERSION;
            for (int i = 0; i < storedCount; i++) {
                int globalId = in.readInt();
                com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState state =
                        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState.getByGlobalId(storageVersion, globalId);
                if (state == null) {
                    IOException ex = new IOException("invalid block state id " + globalId + " at index " + i);
                    quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                    throw ex;
                }
                if (legacy256) {
                    // Legacy layout was y=0..255 in 16*16*256. Map into -64..319 at same Y.
                    int y = i / 256;
                    int rem = i % 256;
                    int z = rem / 16;
                    int x = rem % 16;
                    int newIndex = ((y - net.vibmc.world.WorldChunk.MIN_Y) * 16 + z) * 16 + x;
                    blocks[newIndex] = state;
                } else {
                    blocks[i] = state;
                }
            }
            // Reject unexpected trailing data
            int trailing = in.read();
            if (trailing != -1) {
                IOException ex = new IOException("unexpected trailing data in chunk file");
                quarantineCorruptChunk(path, chunkX, chunkZ, ex);
                throw ex;
            }
            return blocks;
        } catch (IOException | RuntimeException e) {
            IOException io = e instanceof IOException ? (IOException) e : new IOException(e);
            if (isCorruptionReadFailure(e)) {
                try {
                    quarantineCorruptChunk(path, chunkX, chunkZ, io);
                } catch (RuntimeException quarantineError) {
                    if (io.getCause() == null) io.initCause(quarantineError);
                    throw new IOException("failed to read chunk " + chunkX + "," + chunkZ, io);
                }
            }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("failed to read chunk " + chunkX + "," + chunkZ, e);
        }
    }

    void quarantineCorruptChunk(Path path, int chunkX, int chunkZ, IOException cause) {
        try {
            if (!Files.isRegularFile(path)) {
                return;
            }
            String name = path.getFileName().toString();
            Path quarantineDir = regionDir.resolve("corrupt");
            Files.createDirectories(quarantineDir);
            String timestamp = String.valueOf(System.currentTimeMillis());
            Path target = quarantineDir.resolve(name + "." + timestamp + ".corrupt");
            try {
                Files.move(path, target);
            } catch (Exception ex) {
                // If move fails, copy as fallback to preserve the original
                try {
                    Files.copy(path, target);
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception deleteEx) {
                        net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
                        if (server != null && server.getLogger() != null) {
                            server.getLogger().warn("Failed to delete corrupt chunk %d,%d at %s after quarantine copy: %s",
                                    chunkX, chunkZ, path, deleteEx.getMessage());
                        } else {
                            System.err.println("Failed to delete corrupt chunk " + chunkX + "," + chunkZ + " at " + path
                                    + " after quarantine copy: " + deleteEx.getMessage());
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
            if (server != null && server.getLogger() != null) {
                server.getLogger().warn("Quarantined corrupt chunk %d,%d to %s: %s", chunkX, chunkZ, target, cause.getMessage());
            } else {
                System.err.println("Quarantined corrupt chunk " + chunkX + "," + chunkZ + " to " + target + ": " + cause.getMessage());
            }
        } catch (Exception ignored) {
        }
    }

    public void writeChunk(int chunkX, int chunkZ, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState[] blocks) throws IOException {
        if (blocks.length <= 0 || blocks.length > MAX_BLOCKS_PER_CHUNK || blocks.length % (16 * 16) != 0) {
            throw new IOException("invalid block count " + blocks.length);
        }
        prepare();
        Path dest = chunkPath(chunkX, chunkZ);
        Path tmp = null;
        try {
            tmp = Files.createTempFile(dest.getParent(), dest.getFileName().toString() + "-", ".tmp");
            try (OutputStream raw = Files.newOutputStream(tmp);
                 DataOutputStream out = new DataOutputStream(
                         new BufferedOutputStream(new GZIPOutputStream(raw)))) {
                out.writeInt(CHUNK_MAGIC);
                out.writeInt(FORMAT_VERSION);
                out.writeInt(chunkX);
                out.writeInt(chunkZ);
                out.writeInt(blocks.length);
                for (int i = 0; i < blocks.length; i++) {
                    if (blocks[i] == null) {
                        throw new IOException("null block state at index " + i);
                    }
                    out.writeInt(blocks[i].getGlobalId());
                }
            }
            beforeMove(tmp, dest);
            moveIntoPlace(tmp, dest);
        } finally {
            if (tmp != null) Files.deleteIfExists(tmp);
        }
    }


    private static String readBoundedString(DataInputStream input, int maximumBytes, String label) throws IOException {
        int length = input.readUnsignedShort();
        if (length > maximumBytes) throw new IOException(label + " is too long");
        byte[] bytes = new byte[length];
        input.readFully(bytes);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void writeBoundedString(DataOutputStream output, String value, int maximumBytes, String label) throws IOException {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length > maximumBytes) throw new IOException(label + " is too long");
        output.writeShort(bytes.length);
        output.write(bytes);
    }

    private Path chunkPath(int chunkX, int chunkZ) {
        return regionDir.resolve("r." + chunkX + "." + chunkZ + ".chunk");
    }

    /** Test hook invoked after temp file is fully written, before atomic move. */
    void beforeMove(Path temporary, Path target) throws IOException {
    }

    private static void moveIntoPlace(Path tmp, Path dest) throws IOException {
        try {
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
