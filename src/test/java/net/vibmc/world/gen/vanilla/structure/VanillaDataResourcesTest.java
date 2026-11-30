package net.vibmc.world.gen.vanilla.structure;

import net.vibmc.world.gen.vanilla.feature.VanillaFeatureCatalog;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies production loads the bundled vanilla datapack from runtime resources. */
class VanillaDataResourcesTest {
    @Test
    void vendoredStructuresAreLoadedFromClasspath() {
        VanillaStructureCatalog catalog = VanillaStructureCatalog.load();
        assertFalse(catalog.structures().isEmpty());
        assertFalse(catalog.sets().isEmpty());
        assertFalse(catalog.pools().isEmpty());
        assertFalse(catalog.processorLists().isEmpty());
        assertFalse(catalog.nbt().isEmpty());
        assertTrue(catalog.nbt().containsKey("minecraft:village/desert/temple/template")
                || catalog.nbt().size() > 100);
    }

    @Test
    void vendoredFeaturesAreLoadedFromClasspath() {
        VanillaFeatureCatalog catalog = VanillaFeatureCatalog.load();
        assertTrue(catalog.features().size() > 10);
    }
}
