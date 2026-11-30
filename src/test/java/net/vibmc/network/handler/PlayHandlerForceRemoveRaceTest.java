package net.vibmc.network.handler;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Regression coverage for #1446: the disconnect fallback must not evict a concurrent relogin. */
class PlayHandlerForceRemoveRaceTest {
    @TempDir
    Path playerDataDir;

    @Test
    void forceRemoveDoesNotEvictNewPlayerWithSameName() throws Exception {
        PlayerManager manager = newManager();
        UUID oldUuid = UUID.randomUUID();
        UUID newUuid = UUID.randomUUID();
        ServerPlayer oldPlayer = newPlayer("SharedName", oldUuid);
        ServerPlayer relogged = newPlayer("sharedname", newUuid);
        inject(manager, oldUuid, "sharedname", oldPlayer); // stale disconnect entry
        inject(manager, newUuid, "sharedname", relogged);  // concurrent relogin owns the name

        forceRemove(manager, oldPlayer);

        assertNull(manager.getPlayer(oldUuid), "stale UUID registration should be removed");
        assertSame(relogged, manager.getPlayer(newUuid), "new UUID registration must survive");
        assertSame(relogged, manager.getPlayer("SHAREDNAME"), "new name registration must survive");
    }

    @Test
    void forceRemoveDoesNotEvictNewPlayerWithSameUuid() throws Exception {
        PlayerManager manager = newManager();
        UUID sharedUuid = UUID.randomUUID();
        ServerPlayer oldPlayer = newPlayer("OldName", sharedUuid);
        ServerPlayer relogged = newPlayer("NewName", sharedUuid);
        inject(manager, sharedUuid, "oldname", oldPlayer);
        inject(manager, sharedUuid, "newname", relogged); // relogin replaced the UUID entry

        forceRemove(manager, oldPlayer);

        assertSame(relogged, manager.getPlayer(sharedUuid), "new UUID instance must survive");
        assertSame(relogged, manager.getPlayer("newname"), "new name registration must survive");
        assertNull(manager.getPlayer("oldname"), "stale name registration should be removed");
    }

    @Test
    void forceRemoveStillCleansUncontestedStaleRegistration() throws Exception {
        PlayerManager manager = newManager();
        ServerPlayer oldPlayer = newPlayer("Leaving", UUID.randomUUID());

        inject(manager, oldPlayer.getUuid(), "leaving", oldPlayer);
        forceRemove(manager, oldPlayer);

        assertNull(manager.getPlayer(oldPlayer.getUuid()));
        assertNull(manager.getPlayer("leaving"));
        assertEquals(0, manager.getOnlineCount());
    }

    private PlayerManager newManager() {
        return new PlayerManager(playerDataDir.resolve("playerdata"));
    }

    private static ServerPlayer newPlayer(String name, UUID uuid) {
        return new ServerPlayer(null, null, name, uuid);
    }

    private static void inject(PlayerManager manager, UUID uuid, String nameKey, ServerPlayer player)
            throws Exception {
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> byUuid = (Map<UUID, ServerPlayer>) field(manager, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) field(manager, "byName");
        byUuid.put(uuid, player);
        byName.put(nameKey.toLowerCase(Locale.ROOT), player);
    }

    private static void forceRemove(PlayerManager manager, ServerPlayer leaving) throws Exception {
        VibMC server = unallocatedServer(manager);
        Method forceRemove = PlayHandler.class.getDeclaredMethod("forceRemoveFromPlayerManager", VibMC.class);
        forceRemove.setAccessible(true);
        forceRemove.invoke(new PlayHandler(leaving), server);
    }

    private static VibMC unallocatedServer(PlayerManager manager) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field unsafeField = unsafeClass.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Object unsafe = unsafeField.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        VibMC server = (VibMC) allocateInstance.invoke(unsafe, VibMC.class);
        Field managerField = VibMC.class.getDeclaredField("playerManager");
        managerField.setAccessible(true);
        managerField.set(server, manager);
        return server;
    }

    private static Object field(Object target, String name) throws Exception {
        Field found = target.getClass().getDeclaredField(name);
        found.setAccessible(true);
        return found.get(target);
    }
}
