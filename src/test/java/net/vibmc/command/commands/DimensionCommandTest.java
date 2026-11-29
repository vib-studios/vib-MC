package net.vibmc.command.commands;

import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import net.vibmc.world.WorldManager;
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

import static org.junit.jupiter.api.Assertions.*;

class DimensionCommandTest {
    @TempDir Path playerData;
    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = (VibMC) Class.forName("sun.misc.Unsafe").getMethod("allocateInstance", Class.class).invoke(unsafe(), VibMC.class);
        setField(server, "logger", new Logger("test", false));
        setField(server, "playerManager", new PlayerManager(playerData));
        WorldManager wm = (WorldManager) Class.forName("sun.misc.Unsafe").getMethod("allocateInstance", Class.class).invoke(unsafe(), WorldManager.class);
        setField(wm, "mainWorld", new World(1L, "world"));
        setField(wm, "netherWorld", new World(-1L, "world_nether"));
        setField(wm, "endWorld", new World(2L, "world_the_end"));
        setField(wm, "worlds", new java.util.HashMap<String, World>() {{ put("world", (World) field(WorldManager.class, wm, "mainWorld")); put("world_nether", (World) field(WorldManager.class, wm, "netherWorld")); put("world_the_end", (World) field(WorldManager.class, wm, "endWorld")); }});
        setField(server, "worldManager", wm);
        setField(VibMC.class, null, "instance", server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void sameDimensionIsRejectedWithoutTransfer() throws Exception {
        World main = VibMC.getInstance().getWorldManager().getMainWorld();
        ServerPlayer target = registerPlayer(main, "Target");
        CountingPlayerManager pm = new CountingPlayerManager(playerData);
        copyPlayers(pm);
        setField(VibMC.getInstance(), "playerManager", pm);

        boolean ok = new DimensionCommand().execute(new CommandSender("CONSOLE"), new String[]{"overworld", "Target"});
        assertFalse(ok);
        assertEquals(0, pm.transfers);
        assertSame(main, target.getWorld());
    }

    private ServerPlayer registerPlayer(World world, String name) throws Exception {
        ServerPlayer player = new ServerPlayer(world, null, name, UUID.randomUUID());
        world.addEntity(player);
        PlayerManager manager = VibMC.getInstance().getPlayerManager();
        @SuppressWarnings("unchecked") Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>) field(PlayerManager.class, manager, "players");
        @SuppressWarnings("unchecked") Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) field(PlayerManager.class, manager, "byName");
        players.put(player.getUuid(), player);
        byName.put(name.toLowerCase(Locale.ROOT), player);
        return player;
    }

    private void copyPlayers(PlayerManager dst) throws Exception {
        PlayerManager src = VibMC.getInstance().getPlayerManager();
        @SuppressWarnings("unchecked") Map<UUID, ServerPlayer> sp = (Map<UUID, ServerPlayer>) field(PlayerManager.class, src, "players");
        @SuppressWarnings("unchecked") Map<String, ServerPlayer> sn = (Map<String, ServerPlayer>) field(PlayerManager.class, src, "byName");
        @SuppressWarnings("unchecked") Map<UUID, ServerPlayer> dp = (Map<UUID, ServerPlayer>) field(PlayerManager.class, dst, "players");
        @SuppressWarnings("unchecked") Map<String, ServerPlayer> dn = (Map<String, ServerPlayer>) field(PlayerManager.class, dst, "byName");
        dp.putAll(sp); dn.putAll(sn);
    }

    static final class CountingPlayerManager extends PlayerManager {
        int transfers;
        CountingPlayerManager(Path p) { super(p); }
        @Override public void transferPlayer(ServerPlayer player, World destination) { transfers++; super.transferPlayer(player, destination); }
    }

    private static Object unsafe() throws Exception { Field f = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); f.setAccessible(true); return f.get(null); }
    private static Object field(Class<?> owner, Object target, String name) throws Exception { Field f = owner.getDeclaredField(name); f.setAccessible(true); return f.get(target); }
    private static void setField(Object target, String name, Object value) throws Exception { setField(target.getClass(), target, name, value); }
    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception { Field f = owner.getDeclaredField(name); f.setAccessible(true); f.set(target, value); }
}
