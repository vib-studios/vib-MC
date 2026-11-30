package net.vibmc.world.gen.vanilla.structure;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/**
 * Test-only NBT writer. These fixtures are hand-built and contain no Mojang assets.
 */
public final class SyntheticFixtures {
    private SyntheticFixtures() {}

    public static void writeJson(Path file, String json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, json.getBytes(StandardCharsets.UTF_8));
    }

    /** Writes a minimal vanilla-format structure template with one palette state per block. */
    public static void writeStructure(Path file, int sizeX, int sizeY, int sizeZ,
                                      List<String> paletteNames,
                                      List<int[]> positions,
                                      List<Integer> states) throws IOException {
        List<Map<String, String>> properties = new ArrayList<>();
        for (int i = 0; i < paletteNames.size(); i++) properties.add(new LinkedHashMap<String, String>());
        List<Map<String, String>> blockNbt = new ArrayList<>();
        for (int i = 0; i < positions.size(); i++) blockNbt.add(new LinkedHashMap<String, String>());
        writeStructure(file, sizeX, sizeY, sizeZ, paletteNames, properties, positions, states, blockNbt);
    }

    /** Writes a structure with palette properties and optional per-block NBT (jigsaw joints). */
    public static void writeStructure(Path file, int sizeX, int sizeY, int sizeZ,
                                      List<String> paletteNames,
                                      List<Map<String, String>> paletteProperties,
                                      List<int[]> positions,
                                      List<Integer> states,
                                      List<Map<String, String>> blockNbt) throws IOException {
        Files.createDirectories(file.getParent());
        try (OutputStream fileOut = Files.newOutputStream(file);
             DataOutputStream out = new DataOutputStream(new GZIPOutputStream(fileOut))) {
            out.writeByte(10);
            writeString(out, "");
            writeIntList(out, "size", new int[]{sizeX, sizeY, sizeZ});

            out.writeByte(9);
            writeString(out, "palette");
            out.writeByte(10);
            out.writeInt(paletteNames.size());
            for (int i = 0; i < paletteNames.size(); i++) {
                // List elements carry no tag byte or name, only their payload.
                writeString(out, "Name", paletteNames.get(i));
                Map<String, String> properties = i < paletteProperties.size()
                        ? paletteProperties.get(i) : new LinkedHashMap<String, String>();
                if (!properties.isEmpty()) {
                    out.writeByte(10);
                    writeString(out, "Properties");
                    writeStringMap(out, properties);
                    out.writeByte(0);
                }
                out.writeByte(0);
            }

            out.writeByte(9);
            writeString(out, "blocks");
            out.writeByte(10);
            out.writeInt(positions.size());
            for (int i = 0; i < positions.size(); i++) {
                writeIntList(out, "pos", positions.get(i));
                out.writeByte(3);
                writeString(out, "state");
                out.writeInt(states.get(i));
                Map<String, String> nbt = i < blockNbt.size()
                        ? blockNbt.get(i) : new LinkedHashMap<String, String>();
                if (!nbt.isEmpty()) {
                    out.writeByte(10);
                    writeString(out, "nbt");
                    writeStringMap(out, nbt);
                    out.writeByte(0);
                }
                out.writeByte(0);
            }
            out.writeByte(0);
        }
    }

    public static Path structureRoot(Path root, String name) {
        return root.resolve("data/minecraft/structure/" + name + ".nbt");
    }

    public static Path worldgenRoot(Path root, String folder, String name) {
        return root.resolve("data/minecraft/worldgen/" + folder + "/" + name + ".json");
    }

    public static void writeStructureSet(Path root, String name, int salt, int spacing,
                                         int separation, String structure, int weight) throws IOException {
        String json = "{\"placement\":{\"type\":\"minecraft:random_spread\",\"salt\":" + salt
                + ",\"spacing\":" + spacing + ",\"separation\":" + separation
                + ",\"offset\":[0,0]},\"structures\":[{\"structure\":\"" + structure
                + "\",\"weight\":" + weight + "}]}";
        writeJson(worldgenRoot(root, "structure_set", name), json);
    }

    public static void writeStructureDefinition(Path root, String name, String biomes) throws IOException {
        writeStructureDefinition(root, name, biomes, "minecraft:empty");
    }

    public static void writeStructureDefinition(Path root, String name, String biomes,
                                                String startPool) throws IOException {
        writeJson(worldgenRoot(root, "structure", name),
                "{\"type\":\"minecraft:jigsaw\",\"biomes\":\"" + biomes
                        + "\",\"start_pool\":\"" + startPool + "\"}");
    }

    /** Writes a hand-built configured/placed tree feature pair. */
    public static void writeTreeFeature(Path root, String name, String trunk, String leaves,
                                        int minHeight, int maxHeight, int radius,
                                        String biomeList, int count, double chance) throws IOException {
        String biomes = biomeList == null || biomeList.isEmpty()
                ? "" : ",\"biomes\":[" + biomeList + "]";
        String configured = "{\"type\":\"minecraft:tree\",\"config\":{"
                + "\"trunk_provider\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"" + trunk + "\"}},"
                + "\"leaves_provider\":{\"type\":\"minecraft:simple_state_provider\",\"state\":{\"Name\":\"" + leaves + "\"}},"
                + "\"height\":{\"type\":\"minecraft:uniform\",\"value\":{\"min_inclusive\":" + minHeight
                + ",\"max_inclusive\":" + maxHeight + "}},\"radius\":" + radius + biomes + "}}";
        writeJson(worldgenRoot(root, "configured_feature", name), configured);
        String placed = "{\"feature\":\"minecraft:" + name + "\",\"placement\":["
                + "{\"type\":\"minecraft:count\",\"count\":" + count + "},"
                + "{\"type\":\"minecraft:rare_filter\",\"chance\":" + chance + "}]}";
        writeJson(worldgenRoot(root, "placed_feature", name), placed);
    }

    private static void writeIntList(DataOutputStream out, String name, int[] values) throws IOException {
        out.writeByte(9);
        writeString(out, name);
        out.writeByte(3);
        out.writeInt(values.length);
        for (int value : values) out.writeInt(value);
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static void writeString(DataOutputStream out, String key, String value) throws IOException {
        out.writeByte(8);
        writeString(out, key);
        writeString(out, value);
    }

    private static void writeStringMap(DataOutputStream out, Map<String, String> values) throws IOException {
        for (Map.Entry<String, String> entry : values.entrySet()) {
            writeString(out, entry.getKey(), entry.getValue());
        }
        out.writeByte(0);
    }

    public static List<int[]> positions(int[]... values) {
        List<int[]> result = new ArrayList<>();
        Collections.addAll(result, values);
        return result;
    }

    public static List<Integer> states(int... values) {
        List<Integer> result = new ArrayList<>();
        for (int value : values) result.add(value);
        return result;
    }

    public static Map<String, String> properties(String key, String value) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(key, value);
        return result;
    }
}
