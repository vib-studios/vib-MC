package net.vibmc.world.gen.vanilla.structure;

import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.gen.vanilla.structure.NbtReader.NbtCompound;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A vanilla structure template (the {@code data/<pack>/structure/*.nbt} format). */
public final class StructureNbt {
    public static final class Block {
        public final int x, y, z;
        public final WrappedBlockState state;
        public final String name;
        public final Map<String, String> properties;
        Block(int x, int y, int z, WrappedBlockState state, String name, Map<String, String> properties) {
            this.x = x; this.y = y; this.z = z; this.state = state;
            this.name = name; this.properties = properties;
        }
    }

    /** A jigsaw joint read from a block's NBT plus its palette facing property. */
    public static final class Jigsaw {
        public final int x, y, z;
        public final String name, target, joint;
        public final BlockFace facing;
        Jigsaw(int x, int y, int z, String name, String target, String joint, BlockFace facing) {
            this.x = x; this.y = y; this.z = z;
            this.name = name; this.target = target; this.joint = joint; this.facing = facing;
        }
    }

    private final String id;
    private final int sizeX, sizeY, sizeZ;
    private final List<Block> blocks;
    private final List<Jigsaw> jigsaws;

    StructureNbt(String id, int sizeX, int sizeY, int sizeZ, List<Block> blocks, List<Jigsaw> jigsaws) {
        this.id = id;
        this.sizeX = sizeX;
        this.sizeY = sizeY;
        this.sizeZ = sizeZ;
        this.blocks = Collections.unmodifiableList(new ArrayList<>(blocks));
        this.jigsaws = Collections.unmodifiableList(new ArrayList<>(jigsaws));
    }

    public String id() { return id; }
    public int sizeX() { return sizeX; }
    public int sizeY() { return sizeY; }
    public int sizeZ() { return sizeZ; }
    public List<Block> blocks() { return blocks; }
    public List<Jigsaw> jigsaws() { return jigsaws; }

    public static StructureNbt read(Path file, String id) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            return read(input, id);
        }
    }

    public static StructureNbt read(URL resource, String id) throws IOException {
        try (InputStream input = resource.openStream()) {
            return read(input, id);
        }
    }

    public static StructureNbt read(InputStream input, String id) throws IOException {
        NbtCompound root = NbtReader.readGzip(input);
        List<Integer> size = root.ints("size");
        if (size.size() != 3) throw new IOException("Structure NBT " + id + " has no valid size");
        int sx = size.get(0), sy = size.get(1), sz = size.get(2);
        if (sx < 1 || sy < 1 || sz < 1 || sx > 1024 || sy > 384 || sz > 1024) {
            throw new IOException("Structure NBT " + id + " has unsupported size " + sx + "," + sy + "," + sz);
        }
        List<String> names = new ArrayList<>();
        List<Map<String, String>> palette = new ArrayList<>();
        for (NbtCompound entry : root.compounds("palette")) {
            names.add(entry.string("Name", "minecraft:air"));
            palette.add(entry.stringMap("Properties"));
        }
        List<Block> blocks = new ArrayList<>();
        List<Jigsaw> jigsaws = new ArrayList<>();
        for (NbtCompound entry : root.compounds("blocks")) {
            List<Integer> position = entry.ints("pos");
            if (position.size() != 3) continue;
            int stateIndex = entry.integer("state", -1);
            if (stateIndex < 0 || stateIndex >= names.size()) continue;
            String blockName = names.get(stateIndex);
            Map<String, String> properties = palette.get(stateIndex);
            WrappedBlockState state = BlockStateResolver.resolve(blockName, properties);
            if (state == null) continue;
            blocks.add(new Block(position.get(0), position.get(1), position.get(2),
                    state, blockName, properties));
            NbtCompound blockNbt = entry.compound("nbt");
            if (blockNbt == null) continue;
            String jointName = blockNbt.string("name", "");
            String target = blockNbt.string("target", "");
            if (jointName.isEmpty() && target.isEmpty()) continue;
            jigsaws.add(new Jigsaw(position.get(0), position.get(1), position.get(2),
                    normalize(jointName), normalize(target),
                    blockNbt.string("joint", "rollable"), facing(properties, blockNbt)));
        }
        return new StructureNbt(id, sx, sy, sz, blocks, jigsaws);
    }

    private static String normalize(String id) {
        if (id.isEmpty() || id.indexOf(':') >= 0) return id;
        return "minecraft:" + id;
    }

    private static BlockFace facing(Map<String, String> properties, NbtCompound nbt) throws IOException {
        String value = properties.get("facing");
        if (value == null || value.isEmpty()) value = nbt.string("facing", "north");
        if (value == null || value.isEmpty()) return BlockFace.NORTH;
        try {
            return BlockFace.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return BlockFace.NORTH;
        }
    }
}
