package net.vibmc.world.structure;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Nether structure placement driven by the same vendored data pipeline as the overworld. */
class NetherStructurePlacementTest {
    @TempDir Path temporaryDirectory;

    private Path netherFixture() throws Exception {
        Path root = temporaryDirectory.resolve("nether-pack");
        SyntheticFixtures.writeStructureDefinition(root, "nether_shrine", "#minecraft:is_nether");
        SyntheticFixtures.writeStructure(SyntheticFixtures.structureRoot(root, "nether_shrine"), 3, 3, 3,
                Arrays.asList("minecraft:glass"),
                SyntheticFixtures.positions(new int[]{1, 0, 1}), SyntheticFixtures.states(0));
        // spacing == separation gives a single-chunk region, so cell (0,0) is chunk (0,0).
        SyntheticFixtures.writeStructureSet(root, "nether_shrines", 7, 1, 0,
                "minecraft:nether_shrine", 1);
        return root;
    }

    @Test
    void netherStructurePlacesOnlyInANetherBiome() throws Exception {
        Path root = netherFixture();
        long seed = dryOverworldSeed();
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(root);
        try {
            World nether = world(seed, "nether-placement", WorldEnvironment.NETHER);
            World overworld = world(seed, "overworld-placement", WorldEnvironment.OVERWORLD);
            assertTrue(overworld.terrainSurfaceAt(8, 8) >= overworld.getSeaLevel(),
                    "overworld fixture center must be dry so the biome gate is the only blocker");

            assertTrue(containsGlass(nether.getChunk(0, 0)),
                    "nether structure should place blocks in a nether biome");
            assertFalse(containsGlass(overworld.getChunk(0, 0)),
                    "nether-only structure must not place in an overworld biome");
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    @Test
    void endWorldStillSkipsStructureDecoration() throws Exception {
        Path root = netherFixture();
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(root);
        try {
            assertFalse(containsGlass(world(31L, "end-placement", WorldEnvironment.END).getChunk(0, 0)),
                    "the end must stay excluded from structure decoration");
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    @Test
    void bundledNetherStructureSetsLoadAndGenerate() throws Exception {
        VanillaStructureRegistry.reload();
        try {
            assertTrue(VanillaStructureRegistry.registryCounts().get("structureSets") > 0,
                    "vendored structure sets should load from the classpath");
            World world = world(260301L, "bundled-nether", WorldEnvironment.NETHER);
            assertNotNull(world.getChunk(0, 0));
            assertNotNull(world.getChunk(2, -1));
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    private World world(long seed, String name, WorldEnvironment environment) {
        return new World(seed, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()), environment);
    }

    private long dryOverworldSeed() {
        for (long seed = 1; seed <= 256; seed++) {
            World probe = world(seed, "surface-probe-" + seed, WorldEnvironment.OVERWORLD);
            if (probe.terrainSurfaceAt(8, 8) >= probe.getSeaLevel()) return seed;
        }
        throw new IllegalStateException("no dry overworld surface found for the fixture center");
    }

    private static boolean containsGlass(WorldChunk chunk) {
        for (WrappedBlockState state : chunk.blocks()) {
            if (Blocks.same(state, Blocks.state("glass"))) return true;
        }
        return false;
    }
}
