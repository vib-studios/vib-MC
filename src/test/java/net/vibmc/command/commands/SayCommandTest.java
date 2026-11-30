package net.vibmc.command.commands;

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

import static org.junit.jupiter.api.Assertions.*;

class SayCommandTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        setField(VibMC.class, server, "playerManager", new CapturingPlayerManager(tempDir.resolve("playerdata")));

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
    void usageIsJsonComponent() {
        CapturingSender sender = new CapturingSender("CONSOLE");
        CapturingPlayerManager pm = (CapturingPlayerManager) VibMC.getInstance().getPlayerManager();

        boolean ok = new SayCommand().execute(sender, new String[0]);

        assertFalse(ok);
        assertEquals(1, sender.messages.size());
        assertEquals("{\"text\":\"§cUsage: /say <message>\"}", sender.messages.get(0));
        assertTrue(pm.broadcasts.isEmpty());
    }

    @Test
    void broadcastEscapesSenderAndMessage() {
        CapturingSender sender = new CapturingSender("Bob\"\\\n");
        CapturingPlayerManager pm = (CapturingPlayerManager) VibMC.getInstance().getPlayerManager();

        boolean ok = new SayCommand().execute(sender, new String[]{"hello", "\"world\"\\\n!"});

        assertTrue(ok);
        assertEquals(1, pm.broadcasts.size());
        String msg = pm.broadcasts.get(0);
        assertTrue(msg.startsWith("{\"text\":"), msg);
        assertTrue(msg.endsWith("\"}"), msg);
        assertTrue(msg.contains("Bob\\\"\\\\\\n"), msg);
        assertTrue(msg.contains("hello \\\"world\\\"\\\\\\n!"), msg);
        assertFalse(msg.contains("Bob\""), "raw sender quote must be escaped: " + msg);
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
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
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
