package net.vibmc.world.structure;

import net.vibmc.world.Blocks;
import net.vibmc.world.gen.vanilla.structure.NbtReader;
import net.vibmc.world.gen.vanilla.structure.StructureNbt;
import net.vibmc.world.gen.vanilla.structure.VanillaStructureCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Coverage for the vanilla NBT/JSON loaders using hand-built fixtures. */
class StructureLoaderTest {
    @TempDir Path temporaryDirectory;

    @Test
    void readsGzipStructureNbtWithPaletteAndPositions() throws Exception {
        Path file = temporaryDirectory.resolve("test/hut.nbt");
        net.vibmc.world.gen.vanilla.structure.SyntheticFixtures.writeStructure(file, 3, 3, 3,
                Arrays.asList("minecraft:glass", "minecraft:stone"),
                net.vibmc.world.gen.vanilla.structure.SyntheticFixtures.positions(
                        new int[]{1, 0, 1}, new int[]{0, 0, 0}),
                net.vibmc.world.gen.vanilla.structure.SyntheticFixtures.states(0, 1));
        StructureNbt template = StructureNbt.read(file, "test:hut");
        assertEquals(3, template.sizeX());
        assertEquals(2, template.blocks().size());
        assertTrue(Blocks.same(template.blocks().get(0).state, Blocks.state("glass")));
        assertTrue(Blocks.same(template.blocks().get(1).state, Blocks.state("stone")));
        assertTrue(NbtReader.readGzip(file).has("size"));
    }

    @Test
    void missingExternalDirectoryProducesEmptyCatalog() {
        VanillaStructureCatalog catalog = VanillaStructureCatalog.load(temporaryDirectory.resolve("absent"));
        assertTrue(catalog.sets().isEmpty());
        assertTrue(catalog.nbt().isEmpty());
    }

    @Test
    void malformedNbtIsSkippedWithoutFailingTheCatalog() throws Exception {
        Path root = temporaryDirectory.resolve("bad");
        Files.createDirectories(root.resolve("data/minecraft/structure"));
        Files.write(root.resolve("data/minecraft/structure/broken.nbt"), new byte[]{1, 2, 3});
        VanillaStructureCatalog catalog = VanillaStructureCatalog.load(root);
        assertTrue(catalog.nbt().isEmpty());
    }
}
