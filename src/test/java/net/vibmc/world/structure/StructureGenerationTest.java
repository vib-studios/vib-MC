package net.vibmc.world.structure;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Structure placement tests backed by synthetic vanilla-format fixtures. */
class StructureGenerationTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("structure-pack");
        SyntheticFixtures.writeStructureDefinition(root, "hut", "#minecraft:is_overworld");
        SyntheticFixtures.writeStructure(SyntheticFixtures.structureRoot(root, "hut"), 3, 3, 3,
                Arrays.asList("minecraft:glass"),
                SyntheticFixtures.positions(new int[]{1, 0, 1}), SyntheticFixtures.states(0));
        SyntheticFixtures.writeStructureSet(root, "huts", 17, 16, 4, "minecraft:hut", 1);
        return root;
    }

    @Test
    void randomSpreadSetPlacesWholeNbtStructure() throws Exception {
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(fixture());
        try {
            World world = new World(42L, "synthetic-structure-generation");
            int[] spawn = VanillaStructureRegistry.spawnPoint(world);
            assertTrue(spawn != null, "fixture should provide a deterministic candidate");
            int centerChunkX = Math.floorDiv(spawn[0], 16);
            int centerChunkZ = Math.floorDiv(spawn[1], 16);
            boolean found = false;
            for (int chunkX = centerChunkX - 2; chunkX <= centerChunkX + 2 && !found; chunkX++) {
                for (int chunkZ = centerChunkZ - 2; chunkZ <= centerChunkZ + 2 && !found; chunkZ++) {
                    WorldChunk chunk = world.getChunk(chunkX, chunkZ);
                    for (WrappedBlockState state : chunk.blocks()) {
                        if (Blocks.same(state, Blocks.state("glass"))) {
                            found = true;
                            break;
                        }
                    }
                }
            }
            assertTrue(found, "synthetic structure NBT should be placed by random_spread");
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    @Test
    void spawnPointIsDeterministicForSameSeed() throws Exception {
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(fixture());
        try {
            int[] first = VanillaStructureRegistry.spawnPoint(new World(12345L, "spawn-a"));
            int[] second = VanillaStructureRegistry.spawnPoint(new World(12345L, "spawn-b"));
            assertNotNull(first, "a loaded structure set should provide a spawn candidate");
            assertArrayEquals(first, second, "same seed must resolve the same structure spawn");
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    @Test
    void missingDataDegradesToNoStructures() {
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(temporaryDirectory.resolve("missing"));
        try {
            assertTrue(VanillaStructureRegistry.registryCounts().get("structureSets") == 0);
            assertTrue(VanillaStructureRegistry.spawnPoint(new World(1L, "empty")) == null);
        } finally {
            VanillaStructureRegistry.clear();
        }
    }
}
