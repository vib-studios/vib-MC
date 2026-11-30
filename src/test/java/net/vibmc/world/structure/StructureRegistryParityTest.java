package net.vibmc.world.structure;

import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry;
import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Determinism checks for vanilla-data registries. */
class StructureRegistryParityTest {
    @TempDir Path temporaryDirectory;

    private Path fixture() throws Exception {
        Path root = temporaryDirectory.resolve("parity-pack");
        SyntheticFixtures.writeStructureDefinition(root, "hut", "#minecraft:is_overworld");
        SyntheticFixtures.writeStructure(SyntheticFixtures.structureRoot(root, "hut"), 3, 3, 3,
                Arrays.asList("minecraft:stone"),
                SyntheticFixtures.positions(new int[]{1, 0, 1}), SyntheticFixtures.states(0));
        SyntheticFixtures.writeStructureSet(root, "huts", 99, 16, 4, "minecraft:hut", 1);
        return root;
    }

    @Test
    void reloadIsDeterministic() throws Exception {
        Path root = fixture();
        VanillaFeatureRegistry.clear();
        VanillaStructureRegistry.reloadFrom(root);
        try {
            int templates = VanillaStructureRegistry.registryCounts().get("templates");
            int sets = VanillaStructureRegistry.registryCounts().get("structureSets");
            VanillaStructureRegistry.reloadFrom(root);
            assertEquals(templates, VanillaStructureRegistry.registryCounts().get("templates"));
            assertEquals(sets, VanillaStructureRegistry.registryCounts().get("structureSets"));
        } finally {
            VanillaStructureRegistry.clear();
        }
    }

    @Test
    void endWorldHasNoStructureSpawn() {
        VanillaStructureRegistry.clear();
        World end = new World(1L, "parity-end", null, WorldEnvironment.END);
        assertNull(VanillaStructureRegistry.spawnPoint(end));
    }

    @Test
    void clearedRegistryHasNoStructuresOrFeatures() {
        VanillaStructureRegistry.clear();
        VanillaFeatureRegistry.clear();
        assertEquals(0, VanillaStructureRegistry.registryCounts().get("structureSets"));
        assertEquals(0, VanillaFeatureRegistry.featureCount());
    }
}
