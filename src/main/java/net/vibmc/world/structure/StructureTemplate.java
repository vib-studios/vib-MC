package net.vibmc.world.structure;

import java.util.Locale;

/**
 * Deprecated compatibility helper for callers that still normalize biome names.
 * Generation no longer uses custom templates; vanilla data is loaded by
 * {@code net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry}.
 */
@Deprecated
public final class StructureTemplate {
    private StructureTemplate() {}

    public static String normalizeBiome(String biome) {
        if (biome == null) return "minecraft:plains";
        String name = biome.trim().toLowerCase(Locale.ROOT);
        if (name.isEmpty()) return "minecraft:plains";
        if (name.equals("hell")) return "minecraft:nether_wastes";
        if (name.equals("sky")) return "minecraft:the_end";
        return name.contains(":") ? name : "minecraft:" + name;
    }
}
