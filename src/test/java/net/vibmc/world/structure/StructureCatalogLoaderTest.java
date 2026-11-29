package net.vibmc.world.structure;

import net.vibmc.world.gen.vanilla.structure.SyntheticFixtures;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Coverage for vanilla structure-set/template-pool JSON parsing. */
class StructureCatalogLoaderTest {
    @TempDir Path temporaryDirectory;

    @Test
    void parsesRandomSpreadPlacementAndWeights() throws Exception {
        Path root = temporaryDirectory.resolve("pack");
        SyntheticFixtures.writeStructureDefinition(root, "hut", "#minecraft:is_forest");
        SyntheticFixtures.writeStructureSet(root, "huts", 4321, 24, 8, "minecraft:hut", 3);

        VanillaStructureCatalog catalog = VanillaStructureCatalog.load(root);
        VanillaStructureCatalog.StructureSet set = catalog.sets().get("minecraft:huts");
        assertTrue(set != null, "structure set should be loaded");
        assertEquals("minecraft:random_spread", set.placement.type);
        assertEquals(4321, set.placement.salt);
        assertEquals(24, set.placement.spacing);
        assertEquals(8, set.placement.separation);
        assertEquals(3, set.structures.get(0).weight);
        assertTrue(catalog.structures().get("minecraft:hut").biomes.contains("#minecraft:is_forest"));
    }

    @Test
    void parsesTemplatePoolsAndProcessorLists() throws Exception {
        Path root = temporaryDirectory.resolve("pack");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "template_pool", "houses"),
                "{\"elements\":[{\"element\":\"minecraft:hut\",\"weight\":2},"
                        + "{\"element\":\"minecraft:well\",\"weight\":1}]}");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "processor_list", "fixed"),
                "{\"processors\":[{\"processor_type\":\"minecraft:axis\","
                        + "\"predicate\":{\"block\":{\"Name\":\"minecraft:stone\"}}}]}");

        VanillaStructureCatalog catalog = VanillaStructureCatalog.load(root);
        assertEquals(2, catalog.pools().get("minecraft:houses").entries.size());
        assertEquals(1, catalog.processorLists().get("minecraft:fixed").size());
    }

    @Test
    void malformedJsonFilesAreSkipped() throws Exception {
        Path root = temporaryDirectory.resolve("broken");
        SyntheticFixtures.writeJson(SyntheticFixtures.worldgenRoot(root, "structure_set", "broken"), "{not json");
        SyntheticFixtures.writeStructureSet(root, "valid", 1, 16, 4, "minecraft:hut", 1);
        VanillaStructureCatalog catalog = VanillaStructureCatalog.load(root);
        assertEquals(1, catalog.sets().size());
    }
}
