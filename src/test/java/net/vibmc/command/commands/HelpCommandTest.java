package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandManager;
import net.vibmc.command.CommandSender;
import net.vibmc.network.packetevents.PacketEventsRuntime;
import net.vibmc.permission.OperatorManager;
import net.vibmc.player.PlayerManager;
import net.vibmc.plugin.PluginManager;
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

class HelpCommandTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        VibMC server = (VibMC) allocateInstance.invoke(unsafe, VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
        setField(VibMC.class, server, "playerManager", new PlayerManager(tempDir.resolve("playerdata")));
        setField(VibMC.class, server, "operatorManager", new OperatorManager(tempDir.resolve("ops.json")));
        setField(VibMC.class, server, "pluginManager", new PluginManager());
        CommandManager commandManager = new CommandManager();
        commandManager.register(new Command("weird", "Desc with \"quote\" and \\slash\nline", "/weird", null) {
            @Override
            public boolean execute(CommandSender sender, String[] args) {
                return true;
            }
        });
        setField(VibMC.class, server, "commandManager", commandManager);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void helpEscapesCommandMetadataInJsonComponents() {
        CapturingSender sender = new CapturingSender();

        boolean ok = new HelpCommand().execute(sender, new String[0]);

        assertTrue(ok);
        assertFalse(sender.messages.isEmpty());
        assertEquals("{\"text\":\"§6--- Commands ---\"}", sender.messages.get(0));
        String weirdLine = sender.messages.stream()
                .filter(m -> m.contains("weird"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing weird command line: " + sender.messages));
        assertTrue(weirdLine.startsWith("{\"text\":"), weirdLine);
        assertTrue(weirdLine.endsWith("\"}"), weirdLine);
        assertTrue(weirdLine.contains("Desc with \\\"quote\\\" and \\\\slash\\nline"), weirdLine);
        assertFalse(weirdLine.contains("Desc with \"quote\""), "raw quotes must be escaped: " + weirdLine);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static final class CapturingSender extends CommandSender {
        final List<String> messages = new ArrayList<String>();

        CapturingSender() {
            super("CONSOLE");
        }

        @Override
        public void sendMessage(String message) {
            messages.add(message);
        }
    }
}
