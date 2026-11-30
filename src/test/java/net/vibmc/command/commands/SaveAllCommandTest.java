package net.vibmc.command.commands;

import net.vibmc.command.CommandSender;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.WorldManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class SaveAllCommandTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));

        WorldManager worldManager = allocate(WorldManager.class);
        setField(WorldManager.class, worldManager, "worlds", new ConcurrentHashMap<String, Object>());
        setField(VibMC.class, server, "worldManager", worldManager);

        setField(VibMC.class, server, "playerManager", new PlayerManager(tempDir.resolve("playerdata")));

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
    void saveAllReportsCountsAsJsonComponent() {
        CapturingSender sender = new CapturingSender();

        boolean ok = new SaveAllCommand().execute(sender, new String[0]);

        assertTrue(ok);
        assertEquals(1, sender.messages.size());
        String message = sender.messages.get(0);
        assertEquals("{\"text\":\"§aSaved 0 chunk(s), 0 entity/ies, and 0 player(s).\"}", message);
        assertTrue(message.startsWith("{\"text\":"), message);
        assertTrue(message.endsWith("\"}"), message);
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
        final List<String> messages = new ArrayList<String>();
        CapturingSender() { super("CONSOLE"); }
        @Override public void sendMessage(String message) { messages.add(message); }
    }
}
