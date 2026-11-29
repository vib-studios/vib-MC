package net.vibmc.command;

import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.permission.OperatorManager;
import net.vibmc.plugin.PluginManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Dispatch-level coverage for command response consistency (#1724). */
class CommandManagerMessageParityTest {
    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        setField(VibMC.class, server, "pluginManager", new PluginManager());

        OperatorManager operators = allocate(OperatorManager.class);
        setField(OperatorManager.class, operators, "operators", new ConcurrentHashMap<>());
        setField(VibMC.class, server, "operatorManager", operators);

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
    void unknownCommandUsesJsonComponent() {
        CapturingSender sender = new CapturingSender("CONSOLE");

        boolean ok = new CommandManager().execute(sender, "/notacommand");

        assertEquals(false, ok);
        assertEquals(1, sender.messages.size());
        assertEquals(JsonText.component("§cUnknown command. Use /help for a list of commands."),
                sender.messages.get(0));
        assertTrue(JsonText.toConsoleText(sender.messages.get(0)).contains("Unknown command."));
    }

    @Test
    void permissionDeniedUsesJsonComponent() throws Exception {
        CapturingSender sender = playerSender("Player");
        CommandManager commands = new CommandManager();

        boolean ok = commands.execute(sender, "/give Player stone");

        assertEquals(false, ok);
        assertEquals(1, sender.messages.size());
        assertEquals(JsonText.component("§cYou don't have permission to use this command."),
                sender.messages.get(0));
        assertTrue(JsonText.toConsoleText(sender.messages.get(0)).contains("don't have permission"));
    }

    @Test
    void blankPermissionStaysUnrestrictedForPlayers() throws Exception {
        CapturingSender sender = playerSender("Player");
        CommandManager commands = new CommandManager();
        BlankPermissionCommand command = new BlankPermissionCommand();
        commands.register(command);

        boolean ok = commands.execute(sender, "/blankpermission");

        assertTrue(ok);
        assertTrue(command.executed);
        assertTrue(sender.messages.isEmpty(), "blank permission must not deny players");
    }

    private static CapturingSender playerSender(String name) throws Exception {
        ServerPlayer player = allocate(ServerPlayer.class);
        setField(Entity.class, player, "uuid", UUID.randomUUID());
        setField(ServerPlayer.class, player, "username", name);
        return new CapturingSender(player);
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

        CapturingSender(ServerPlayer player) {
            super(player);
        }

        @Override
        public void sendMessage(String message) {
            messages.add(message);
        }
    }

    private static final class BlankPermissionCommand extends Command {
        boolean executed;

        BlankPermissionCommand() {
            super("blankpermission", "test", "/blankpermission", "");
        }

        @Override
        public boolean execute(CommandSender sender, String[] args) {
            executed = true;
            return true;
        }
    }
}
