package net.vibmc.world.gen.vanilla.structure;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Tiny read-only NBT decoder for vanilla structure templates. It understands every NBT tag
 * type but deliberately exposes only the accessors the structure loader needs.
 */
public final class NbtReader {
    private static final int MAX_STRING = 1 << 20;
    private static final int MAX_ARRAY = 1 << 24;
    private static final int MAX_LIST = 1 << 20;
    private static final int MAX_DEPTH = 64;

    private NbtReader() {}

    public static NbtCompound readGzip(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            return readGzip(input);
        }
    }

    /** Reads classpath NBT resources, which are not always backed by a {@link Path}. */
    public static NbtCompound readGzip(InputStream input) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int count;
        while ((count = input.read(chunk)) >= 0) buffer.write(chunk, 0, count);
        byte[] bytes = buffer.toByteArray();
        if (bytes.length > 2 && (bytes[0] & 0xFF) == 0x1F && (bytes[1] & 0xFF) == 0x8B) {
            try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                return read(in);
            }
        }
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            return read(in);
        }
    }

    /** Reads a root compound from either gzip-compressed or uncompressed NBT. */
    public static NbtCompound read(InputStream input) throws IOException {
        PushbackInputStream pushback = new PushbackInputStream(input, 2);
        int first = pushback.read();
        if (first < 0) throw new IOException("Empty NBT stream");
        int second = pushback.read();
        if (second >= 0) pushback.unread(new byte[]{(byte) first, (byte) second});
        InputStream source = (first == 0x1F && second == 0x8B) ? new GZIPInputStream(pushback) : pushback;
        try (DataInputStream data = new DataInputStream(source)) {
            int tag = data.readUnsignedByte();
            if (tag != 10) throw new IOException("Expected a compound NBT root, got tag " + tag);
            String name = readString(data);
            Value value = readValue(data, tag, 0);
            return new NbtCompound(name, value.asMap());
        }
    }

    private static Value readValue(DataInputStream data, int tag, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("NBT nesting too deep");
        switch (tag) {
            case 0: return new Value(tag, null);
            case 1: return new Value(tag, data.readByte());
            case 2: return new Value(tag, data.readShort());
            case 3: return new Value(tag, data.readInt());
            case 4: return new Value(tag, data.readLong());
            case 5: return new Value(tag, data.readFloat());
            case 6: return new Value(tag, data.readDouble());
            case 7: {
                int length = data.readInt();
                checkLength(length, MAX_ARRAY, "byte array");
                byte[] value = new byte[length];
                data.readFully(value);
                return new Value(tag, value);
            }
            case 8: return new Value(tag, readString(data));
            case 9: {
                int element = data.readUnsignedByte();
                int length = data.readInt();
                checkLength(length, MAX_LIST, "list");
                List<Value> values = new ArrayList<>(Math.min(length, 1024));
                for (int i = 0; i < length; i++) values.add(readValue(data, element, depth + 1));
                return new Value(tag, values);
            }
            case 10: {
                Map<String, Value> children = new LinkedHashMap<>();
                while (true) {
                    int childTag = data.readUnsignedByte();
                    if (childTag == 0) break;
                    String childName = readString(data);
                    children.put(childName, readValue(data, childTag, depth + 1));
                }
                return new Value(tag, children);
            }
            case 11: {
                int length = data.readInt();
                checkLength(length, MAX_ARRAY / 4, "int array");
                int[] value = new int[length];
                for (int i = 0; i < length; i++) value[i] = data.readInt();
                return new Value(tag, value);
            }
            case 12: {
                int length = data.readInt();
                checkLength(length, MAX_ARRAY / 8, "long array");
                long[] value = new long[length];
                for (int i = 0; i < length; i++) value[i] = data.readLong();
                return new Value(tag, value);
            }
            default: throw new IOException("Unknown NBT tag " + tag);
        }
    }

    private static String readString(DataInputStream data) throws IOException {
        int length = data.readUnsignedShort();
        if (length > MAX_STRING) throw new IOException("NBT string too long: " + length);
        byte[] bytes = new byte[length];
        data.readFully(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void checkLength(int length, int limit, String what) throws IOException {
        if (length < 0 || length > limit) throw new IOException("Invalid NBT " + what + " length " + length);
    }

    private static final class Value {
        final int tag;
        final Object value;
        Value(int tag, Object value) { this.tag = tag; this.value = value; }

        Map<String, Value> asMap() throws IOException {
            if (tag != 10) throw new IOException("Expected an NBT compound, got tag " + tag);
            @SuppressWarnings("unchecked") Map<String, Value> map = (Map<String, Value>) value;
            return map;
        }
        List<Value> asList() throws IOException {
            if (tag != 9) throw new IOException("Expected an NBT list, got tag " + tag);
            @SuppressWarnings("unchecked") List<Value> list = (List<Value>) value;
            return list;
        }
    }

    public static final class NbtCompound {
        private final Map<String, Value> children;
        NbtCompound(String name, Map<String, Value> children) {
            this.name = name;
            this.children = children;
        }
        private final String name;
        public String name() { return name; }
        public boolean has(String key) { return children.containsKey(key); }
        public String string(String key, String fallback) throws IOException {
            Value value = children.get(key);
            if (value == null || value.tag == 0) return fallback;
            if (value.tag != 8) throw new IOException("NBT " + key + " is not a string");
            return (String) value.value;
        }
        public int integer(String key, int fallback) throws IOException {
            Value value = children.get(key);
            if (value == null || value.tag == 0) return fallback;
            if (value.tag != 3) throw new IOException("NBT " + key + " is not an int");
            return (Integer) value.value;
        }
        public NbtCompound compound(String key) throws IOException {
            Value value = children.get(key);
            if (value == null || value.tag == 0) return null;
            return new NbtCompound(key, value.asMap());
        }
        public List<NbtCompound> compounds(String key) throws IOException {
            Value value = children.get(key);
            if (value == null || value.tag == 0) return Collections.emptyList();
            List<NbtCompound> result = new ArrayList<>();
            for (Value child : value.asList()) {
                if (child.tag == 10) result.add(new NbtCompound(key, child.asMap()));
            }
            return result;
        }
        public List<Integer> ints(String key) throws IOException {
            Value value = children.get(key);
            if (value == null || value.tag == 0) return Collections.emptyList();
            List<Integer> result = new ArrayList<>();
            if (value.tag == 11) {
                for (int number : (int[]) value.value) result.add(number);
            } else {
                for (Value child : value.asList()) if (child.tag == 3) result.add((Integer) child.value);
            }
            return result;
        }
        public Map<String, String> stringMap(String key) throws IOException {
            NbtCompound compound = compound(key);
            if (compound == null) return Collections.emptyMap();
            Map<String, String> result = new LinkedHashMap<>();
            for (Map.Entry<String, Value> entry : compound.children.entrySet()) {
                if (entry.getValue().tag == 8) result.put(entry.getKey(), (String) entry.getValue().value);
            }
            return result;
        }
    }
}
