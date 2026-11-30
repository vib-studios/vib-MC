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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TeleportCommandTest {
    @TempDir
    Path playerData;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = (VibMC) Class.forName("sun.misc.Unsafe")
                .getMethod("allocateInstance", Class.class)
                .invoke(unsafe(), VibMC.class);
        setField(server, "logger", new Logger("test", false));
        setField(server, "playerManager", new PlayerManager(playerData));
        setField(VibMC.class, null, "instance", server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void consoleCanTeleportTargetToCoordinates() throws Exception {
        ServerPlayer target = registerPlayer("Target", 0, 64, 0);

        assertTrue(new TeleportCommand().execute(
                new CommandSender("CONSOLE"), new String[]{"Target", "10", "20", "30"}));
        assertEquals(10, target.getX(), 1e-6);
        assertEquals(20, target.getY(), 1e-6);
        assertEquals(30, target.getZ(), 1e-6);
    }

    @Test
    void consoleCanTeleportTargetToAnotherPlayer() throws Exception {
        ServerPlayer target = registerPlayer("Target", 0, 64, 0);
        ServerPlayer destination = registerPlayer("Destination", 5, 70, -8);

        assertTrue(new TeleportCommand().execute(
                new CommandSender("CONSOLE"), new String[]{"Target", "Destination"}));
        assertEquals(destination.getX(), target.getX(), 1e-6);
        assertEquals(destination.getY(), target.getY(), 1e-6);
        assertEquals(destination.getZ(), target.getZ(), 1e-6);
    }

    @Test
    void teleportToPlayerMovesTargetAcrossWorlds() throws Exception {
        World destinationWorld = new World(2L, "world_nether");
        ServerPlayer target = registerPlayer("Target", 0, 64, 0);
        ServerPlayer destination = new ServerPlayer(destinationWorld, null, "Dest", UUID.randomUUID());
        destination.setPosition(5, 70, -8);
        registerExistingPlayer(destination);

        assertTrue(new TeleportCommand().execute(
                new CommandSender("CONSOLE"), new String[]{"Target", "Dest"}));
        assertEquals(destinationWorld, target.getWorld());
        assertEquals(5, target.getX(), 1e-6);
        assertEquals(70, target.getY(), 1e-6);
        assertEquals(-8, target.getZ(), 1e-6);
    }

    @Test
    void invalidTargetCoordinatesDoNotMovePlayer() throws Exception {
        ServerPlayer target = registerPlayer("Target", 1, 64, 2);

        assertFalse(new TeleportCommand().execute(
                new CommandSender("CONSOLE"), new String[]{"Target", "NaN", "20", "30"}));
        assertFalse(new TeleportCommand().execute(
                new CommandSender("CONSOLE"), new String[]{"Target", "1e309", "20", "30"}));
        assertEquals(1, target.getX(), 1e-6);
        assertEquals(64, target.getY(), 1e-6);
        assertEquals(2, target.getZ(), 1e-6);
    }

    @Test
    void playerSelfCoordinateFormStillWorks() throws Exception {
        ServerPlayer self = registerPlayer("Self", 0, 64, 0);

        assertTrue(new TeleportCommand().execute(
                new CommandSender(self), new String[]{"1", "2", "3"}));
        assertEquals(1, self.getX(), 1e-6);
        assertEquals(2, self.getY(), 1e-6);
        assertEquals(3, self.getZ(), 1e-6);
    }

    @Test
    void messagesAreJsonSafeForSpecialUsernames() throws Exception {
        ServerPlayer target = registerPlayer("Bad\"name\\\n", 0, 64, 0);
        CapturingSender sender = new CapturingSender();

        assertTrue(new TeleportCommand().execute(sender, new String[]{"Bad\"name\\\n", "1", "2", "3"}));

        assertEquals(1, target.getX(), 1e-6);
        assertEquals(1, sender.messages.size());
        String msg = sender.messages.get(0);
        assertTrue(msg.startsWith("{\"text\":"), msg);
        assertTrue(msg.contains("Bad\\\"name\\\\\\n"), msg);
        assertTrue(msg.endsWith("\"}"), msg);
    }

    @Test
    void errorMessagesUseJsonComponent() {
        CapturingSender sender = new CapturingSender();

        assertFalse(new TeleportCommand().execute(sender, new String[]{"missing"}));

        assertEquals("{\"text\":\"§cPlayer not found.\"}", sender.last());
    }

    private ServerPlayer registerPlayer(String name, double x, double y, double z) throws Exception {
        ServerPlayer player = new ServerPlayer(new World(1L, "world"), null, name, UUID.randomUUID());
        player.setPosition(x, y, z);
        registerExistingPlayer(player);
        return player;
    }

    private void registerExistingPlayer(ServerPlayer player) throws Exception {
        PlayerManager manager = VibMC.getInstance().getPlayerManager();
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>)
                field(PlayerManager.class, manager, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>)
                field(PlayerManager.class, manager, "byName");
        players.put(player.getUuid(), player);
        byName.put(player.getUsername().toLowerCase(Locale.ROOT), player);
    }

    private static Object unsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return field.get(null);
    }

    private static Object field(Class<?> owner, Object target, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        setField(target.getClass(), target, name, value);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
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
