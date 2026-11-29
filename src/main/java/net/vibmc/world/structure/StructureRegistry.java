package net.vibmc.world.structure;

import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry;

import java.io.IOException;
import java.util.Map;

/**
 * Backwards-compatible facade. Generation is now driven entirely by vendored vanilla data;
 * the old .vstruct/.vpool/.vstructure templates are no longer read.
 *
 * @deprecated call the vanilla registries directly.
 */
@Deprecated
public final class StructureRegistry {
    private StructureRegistry() {}

    public static void reload() throws IOException {
        VanillaStructureRegistry.reload();
        VanillaFeatureRegistry.reload();
    }

    public static void clear() {
        VanillaStructureRegistry.clear();
        VanillaFeatureRegistry.clear();
    }

    public static void decorate(WorldChunk chunk, World world) {
        VanillaStructureRegistry.decorate(chunk, world);
        VanillaFeatureRegistry.decorate(chunk, world);
    }

    public static int[] spawnPoint(World world) {
        return VanillaStructureRegistry.spawnPoint(world);
    }

    public static Map<String, Integer> registryCounts() {
        return VanillaStructureRegistry.registryCounts();
    }
}
