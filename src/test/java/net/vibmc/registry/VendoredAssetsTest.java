package net.vibmc.registry;

import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VendoredAssetsTest {

    @Test
    void requiredViaVersionAssetsAreBundledAndNonEmpty() throws Exception {
        String[] required = {
                "/vendored/viaversion-mappings/block-connections.json",
                "/vendored/viaversion-mappings/dimension-registry-1.16.2.nbt",
                "/vendored/viaversion-mappings/mappings-26.2to26.3.nbt",
                "/vendored/viaversion-mappings/block-transformer-registry-26.3.nbt"
        };
        for (String path : required) {
            try (InputStream in = getClass().getResourceAsStream(path)) {
                assertNotNull(in, "missing vendored asset: " + path);
                assertTrue(in.read() != -1, "empty vendored asset: " + path);
            }
        }
    }
}
