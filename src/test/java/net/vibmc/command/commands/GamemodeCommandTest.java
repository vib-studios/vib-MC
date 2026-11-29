package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.GameMode;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class GamemodeCommandTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        setField(VibMC.class, server, "playerManager", new NoopPlayerManager(tempDir.resolve("playerdata")));
        setField(VibMC.class, null, "instance", server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        setField(VibMC.class, null, "instance", previousServer);
    }

    @Test
    void requiresExplicitGamemodePermission() {
        Command command = new GamemodeCommand();

        assertEquals("gamemode", command.getName());
        assertEquals("vibmc.command.gamemode", command.getPermission());
    }

    @Test
    void usageErrorIsJsonComponent() {
        CapturingSender sender = new CapturingSender();

        assertFalse(new GamemodeCommand().execute(sender, new String[0]));

        assertEquals("{\"text\":\"§cUsage: /gamemode <mode> [player]\"}", sender.last());
    }

    @Test
    void invalidModeIsJsonComponent() {
        CapturingSender sender = new CapturingSender();

        assertFalse(new GamemodeCommand().execute(sender, new String[]{"nope"}));

        assertEquals("{\"text\":\"§cInvalid game mode. Use survival, creative, adventure or spectator.\"}", sender.last());
    }

    @Test
    void playerNotFoundIsJsonComponent() {
        CapturingSender sender = new CapturingSender();

        assertFalse(new GamemodeCommand().execute(sender, new String[]{"survival", "missing"}));

        assertEquals("{\"text\":\"§cPlayer not found.\"}", sender.last());
    }

    @Test
    void successMessageEscapesUsernameInJson() throws Exception {
        PlayerManager pm = VibMC.getInstance().getPlayerManager();
        ServerPlayer target = new ServerPlayer(null, null, "Bad\"name\\\n", UUID.randomUUID());
        registerPlayer(pm, target);
        CapturingSender sender = new CapturingSender();

        assertTrue(new GamemodeCommand().execute(sender, new String[]{"creative", target.getUsername()}));

        assertEquals(GameMode.CREATIVE, target.getGameModeEnum());
        assertEquals(1, sender.messages.size());
        String msg = sender.messages.get(0);
        assertTrue(msg.startsWith("{\"text\":"), msg);
        assertTrue(msg.contains("Bad\\\"name\\\\\\n"), msg);
        assertTrue(msg.contains("creative"), msg);
        assertTrue(msg.endsWith("\"}"), msg);
    }

    private static void registerPlayer(PlayerManager manager, ServerPlayer player) throws Exception {
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>) getField(PlayerManager.class, manager, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) getField(PlayerManager.class, manager, "byName");
        players.put(player.getUuid(), player);
        byName.put(player.getUsername().toLowerCase(Locale.ROOT), player);
    }

    private static Object getField(Class<?> owner, Object target, String name) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static <T> T allocate(Class<T> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field f = unsafeClass.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        return type.cast(unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, type));
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static final class NoopPlayerManager extends PlayerManager {
        NoopPlayerManager(Path playerDataDir) {
            super(playerDataDir);
        }

        @Override
        public void updateGameModeVisibility(ServerPlayer player) {
            // no-op in unit test: avoids PacketEvents user dependency
        }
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

        String last() {
            return messages.get(messages.size() - 1);
        }
    }
}
