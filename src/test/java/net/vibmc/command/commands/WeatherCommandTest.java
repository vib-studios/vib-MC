package net.vibmc.command.commands;

import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.WorldManager;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class WeatherCommandTest {
    @TempDir
    Path tempDir;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = allocate(VibMC.class);
        setField(VibMC.class, server, "logger", new Logger("test", false));
        setField(VibMC.class, server, "playerManager", new PlayerManager(tempDir.resolve("playerdata")));
        setField(VibMC.class, server, "worldManager", stubWorldManager());
        setField(VibMC.class, null, "instance", server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void playerInNetherSetsNetherWeather() throws Exception {
        WorldManager wm = VibMC.getInstance().getWorldManager();
        wm.getMainWorld().weatherSystem().setWeather("clear");
        wm.getNetherWorld().weatherSystem().setWeather("clear");
        ServerPlayer player = new ServerPlayer(wm.getNetherWorld(), null, "Alex", UUID.randomUUID());
        wm.getNetherWorld().addEntity(player);

        assertTrue(new WeatherCommand().execute(new CommandSender(player), new String[]{"rain"}));

        assertEquals("rain", wm.getNetherWorld().weatherSystem().weather());
        assertEquals("clear", wm.getMainWorld().weatherSystem().weather());
    }

    @Test
    void consoleUsesMainWorld() throws Exception {
        WorldManager wm = VibMC.getInstance().getWorldManager();
        wm.getMainWorld().weatherSystem().setWeather("clear");
        wm.getNetherWorld().weatherSystem().setWeather("clear");

        assertTrue(new WeatherCommand().execute(new CommandSender("CONSOLE"), new String[]{"thunder"}));

        assertEquals("thunder", wm.getMainWorld().weatherSystem().weather());
        assertEquals("clear", wm.getNetherWorld().weatherSystem().weather());
    }

    @Test
    void invalidWeatherIsRejected() throws Exception {
        WorldManager wm = VibMC.getInstance().getWorldManager();
        wm.getMainWorld().weatherSystem().setWeather("clear");

        assertFalse(new WeatherCommand().execute(new CommandSender("CONSOLE"), new String[]{"snow"}));

        assertEquals("clear", wm.getMainWorld().weatherSystem().weather());
    }

    @Test
    void sendsJsonSafeComponentMessages() {
        CapturingSender sender = new CapturingSender();
        WeatherCommand command = new WeatherCommand();

        assertFalse(command.execute(sender, new String[0]));
        assertTrue(command.execute(sender, new String[]{"rain"}));
        assertFalse(command.execute(sender, new String[]{"bad\"weather\n"}));

        assertEquals("{\"text\":\"§cUsage: /weather <clear|rain|thunder>\"}", sender.messages.get(0));
        assertEquals("{\"text\":\"§aWeather set to rain.\"}", sender.messages.get(1));
        assertEquals("{\"text\":\"§cInvalid weather. Use clear, rain or thunder.\"}", sender.messages.get(2));
        for (String message : sender.messages) {
            assertTrue(message.startsWith("{\"text\":\""), message);
            assertTrue(message.endsWith("\"}"), message);
        }
    }

    private WorldManager stubWorldManager() throws Exception {
        World main = new World(1L, "world", new WorldStorage(tempDir.resolve("world").toString()), WorldEnvironment.OVERWORLD);
        World nether = new World(1L, "world_nether", new WorldStorage(tempDir.resolve("world_nether").toString()), WorldEnvironment.NETHER);
        World end = new World(1L, "world_the_end", new WorldStorage(tempDir.resolve("world_the_end").toString()), WorldEnvironment.END);
        WorldManager wm = allocate(WorldManager.class);
        Map<String, World> worlds = new ConcurrentHashMap<String, World>();
        worlds.put(main.name(), main);
        worlds.put(nether.name(), nether);
        worlds.put(end.name(), end);
        setField(WorldManager.class, wm, "worlds", worlds);
        setField(WorldManager.class, wm, "mainWorld", main);
        setField(WorldManager.class, wm, "netherWorld", nether);
        setField(WorldManager.class, wm, "endWorld", end);
        return wm;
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
