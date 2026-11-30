package net.vibmc.command.commands;

import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ListCommandTest {
    @TempDir
    Path playerData;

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
        setField(VibMC.class, server, "playerManager", new PlayerManager(playerData));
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
    void listEscapesPlayerNamesInJsonComponent() throws Exception {
        World world = new World(1L, "list-test");
        ServerPlayer player = registerPlayer(world, "Bad\"name\\\n");
        CapturingSender sender = new CapturingSender();

        boolean ok = new ListCommand().execute(sender, new String[0]);

        assertTrue(ok);
        assertEquals(1, sender.messages.size());
        String message = sender.messages.get(0);
        assertTrue(message.startsWith("{\"text\":"), "should be a JSON text component: " + message);
        assertTrue(message.contains("Bad\\\"name\\\\\\n"), "special chars should be JSON-escaped: " + message);
        assertTrue(message.endsWith("\"}"), "should be a valid component: " + message);
    }

    @Test
    void listReportsEmptyServer() {
        CapturingSender sender = new CapturingSender();

        boolean ok = new ListCommand().execute(sender, new String[0]);

        assertTrue(ok);
        assertEquals(1, sender.messages.size());
        assertEquals("{\"text\":\"§7There are no players online.\"}", sender.messages.get(0));
    }

    private ServerPlayer registerPlayer(World world, String name) throws Exception {
        ServerPlayer player = new ServerPlayer(world, null, name, UUID.randomUUID());
        world.addEntity(player);
        PlayerManager manager = VibMC.getInstance().getPlayerManager();
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>) field(PlayerManager.class, manager, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) field(PlayerManager.class, manager, "byName");
        players.put(player.getUuid(), player);
        byName.put(name.toLowerCase(Locale.ROOT), player);
        return player;
    }

    private static Object field(Class<?> owner, Object target, String name) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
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
