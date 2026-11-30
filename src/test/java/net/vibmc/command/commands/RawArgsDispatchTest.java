package net.vibmc.command.commands;

import net.vibmc.command.CommandManager;
import net.vibmc.command.CommandSender;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dispatch-level coverage for raw-argument commands (#1781). */
class RawArgsDispatchTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;
    private CapturingPlayerManager playerManager;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        playerManager = new CapturingPlayerManager(tempDir.resolve("playerdata"));
        setField(VibMC.class, server, "playerManager", playerManager);

        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void sayKeepsInternalSpacesThroughDispatch() {
        CapturingSender sender = new CapturingSender("CONSOLE");

        boolean ok = new CommandManager().execute(sender, "/say hello   world");

        assertTrue(ok);
        assertEquals(1, playerManager.broadcasts.size());
        assertTrue(playerManager.broadcasts.get(0).contains("hello   world"),
                "internal spaces must survive dispatch: " + playerManager.broadcasts.get(0));
    }

    @Test
    void meKeepsInternalSpacesThroughDispatch() {
        CapturingSender sender = new CapturingSender("CONSOLE");

        boolean ok = new CommandManager().execute(sender, "/me waves   twice");

        assertTrue(ok);
        assertEquals(1, playerManager.broadcasts.size());
        assertTrue(playerManager.broadcasts.get(0).contains("* CONSOLE waves   twice"),
                "internal spaces must survive dispatch: " + playerManager.broadcasts.get(0));
    }

    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        return (T) allocateInstance.invoke(unsafe, type);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class CapturingSender extends CommandSender {
        final List<String> messages = new ArrayList<>();

        CapturingSender(String name) {
            super(name);
        }

        @Override
        public void sendMessage(String message) {
            messages.add(message);
        }
    }

    private static final class CapturingPlayerManager extends PlayerManager {
        final List<String> broadcasts = new ArrayList<>();

        CapturingPlayerManager(Path playerDataDir) {
            super(playerDataDir);
        }

        @Override
        public void broadcastMessage(String message) {
            broadcasts.add(message);
        }
    }
}
