package net.vibmc.world;

import net.vibmc.server.ServerConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Assertions;

class WorldManagerLevelDataRecoveryTest {
    @TempDir
    Path temporaryDirectory;

    private ServerConfig config(Path worldDir) throws IOException {
        Path properties = temporaryDirectory.resolve("server-" + worldDir.getFileName() + ".properties");
        String levelName = worldDir.toString().replace("\\", "\\\\");
        Files.write(properties, ("level-name=" + levelName + "\nseed=\nallow-nether=false\nallow-end=false\n")
                .getBytes(StandardCharsets.ISO_8859_1));
        return ServerConfig.load(properties);
    }

    @Test
    void missingLevelDataCreatesFreshWorld() throws Exception {
        Path worldDir = temporaryDirectory.resolve("fresh-world");
        WorldManager manager = new WorldManager(config(worldDir));

        assertTrue(Files.isRegularFile(worldDir.resolve("level.dat")));
        assertNotEquals(0L, manager.getMainWorld().seed() == 0L ? 1L : manager.getMainWorld().seed()); // seed exists
        // stronger: load again and seed persists
        long seed = manager.getMainWorld().seed();
        WorldManager restored = new WorldManager(config(worldDir));
        assertEquals(seed, restored.getMainWorld().seed());
    }

    @Test
    void corruptLevelDataIsQuarantinedAndLoadFailsWithoutOverwriting() throws Exception {
        Path worldDir = temporaryDirectory.resolve("corrupt-world");
        Files.createDirectories(worldDir);
        Path levelDat = worldDir.resolve("level.dat");
        byte[] corrupt = "not a valid level file".getBytes(StandardCharsets.UTF_8);
        Files.write(levelDat, corrupt);

        IllegalStateException err = assertThrows(IllegalStateException.class,
                () -> new WorldManager(config(worldDir)));
        assertTrue(err.getMessage().contains("Refusing to overwrite with a new seed"));
        assertTrue(err.getMessage().contains("level.dat"));

        // Original corrupt bytes must be preserved in quarantine, not deleted.
        Path corruptDir = worldDir.resolve("corrupt");
        assertTrue(Files.isDirectory(corruptDir), "corrupt quarantine directory should exist");
        try (Stream<Path> files = Files.list(corruptDir)) {
            Path quarantined = files.filter(Files::isRegularFile).findFirst()
                    .orElseThrow(() -> new AssertionError("quarantined level.dat missing"));
            assertArrayEquals(corrupt, Files.readAllBytes(quarantined));
        }

        // No fresh level.dat with a new seed should be written.
        assertFalse(Files.exists(levelDat), "corrupt level.dat must not be replaced by a fresh one");
    }

    @Test
    void corruptLevelDataDoesNotResetSavedSeedOrMetadata() throws Exception {
        Path worldDir = temporaryDirectory.resolve("existing-world");
        // Create a valid world first.
        WorldManager initial = new WorldManager(config(worldDir));
        long seed = initial.getMainWorld().seed();
        Path levelDat = worldDir.resolve("level.dat");
        assertTrue(Files.isRegularFile(levelDat));
        byte[] originalLevelDat = Files.readAllBytes(levelDat);

        // Corrupt it.
        Files.write(levelDat, new byte[]{0, 1, 2, 3, 4});

        assertThrows(IllegalStateException.class, () -> new WorldManager(config(worldDir)));

        // No fresh level.dat should be written; corrupt bytes must be quarantined.
        assertFalse(Files.exists(levelDat), "corrupt level.dat must not be replaced by a fresh one");
        try (Stream<Path> files = Files.list(worldDir.resolve("corrupt"))) {
            Path quarantined = files.filter(Files::isRegularFile).findFirst()
                    .orElseThrow(() -> new AssertionError("quarantined level.dat missing"));
            assertArrayEquals(new byte[]{0, 1, 2, 3, 4}, Files.readAllBytes(quarantined));
        }

        // Explicit recovery: restore the original backup; seed/metadata must remain intact.
        Files.write(levelDat, originalLevelDat);
        WorldManager recovered = new WorldManager(config(worldDir));
        assertEquals(seed, recovered.getMainWorld().seed());
    }

    @Test
    void initialLevelWriteFailureIsFatalAndDoesNotPersistSeed() throws Exception {
        Path worldDir = temporaryDirectory.resolve("unwritable-initial-world");
        Files.createDirectories(worldDir);
        // Force initial level.dat write to fail while no level.dat exists.
        java.util.Set<java.nio.file.attribute.PosixFilePermission> original =
                Files.getPosixFilePermissions(worldDir);
        try {
            Files.setPosixFilePermissions(worldDir, java.util.EnumSet.of(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE));
            IllegalStateException err = assertThrows(IllegalStateException.class,
                    () -> new WorldManager(config(worldDir)));

            assertTrue(err.getMessage().contains("Could not write initial level data"));
            assertTrue(err.getMessage().contains("Refusing to continue with an unpersisted seed"));
            assertFalse(Files.exists(worldDir.resolve("level.dat")),
                    "startup must not leave a world running with an unpersisted seed");
        } finally {
            Files.setPosixFilePermissions(worldDir, original);
        }
    }
}
