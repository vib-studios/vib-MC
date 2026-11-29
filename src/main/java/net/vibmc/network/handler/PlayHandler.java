package net.vibmc.network.handler;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.server.VibMC;

/** Play packets are handled by PacketEvents listeners; this object owns disconnect cleanup. */
public final class PlayHandler implements PacketHandler {
    private final ServerPlayer player;

    public PlayHandler(ServerPlayer player) {
        this.player = player;
    }

    @Override
    public void onDisconnect(ServerPlayer connection, String reason) {
        VibMC server = VibMC.getInstance();
        Runnable cleanup = () -> cleanupDisconnect(server, reason);
        if (!server.executeCriticalOnMainThread(cleanup)) {
            server.getLogger().severe(
                    "Critical disconnect cleanup could not be queued for %s; running fallback cleanup",
                    player.getUsername());
            cleanupDisconnect(server, reason);
        }
    }

    private void cleanupDisconnect(VibMC server, String reason) {
        try {
            server.getPlayerManager().removePlayer(player);
        } catch (Throwable error) {
            server.getLogger().severe("Disconnect cleanup failed while removing %s from PlayerManager: %s",
                    player.getUsername(), error);
            forceRemoveFromPlayerManager(server);
        }
        try {
            if (player.isInWorld()) player.getWorld().removeEntity(player);
        } catch (Throwable error) {
            server.getLogger().severe("Disconnect cleanup failed while removing %s from world: %s",
                    player.getUsername(), error);
        }
        try {
            // Keep the PacketEvents User registered until authoritative gameplay removal has
            // completed; tick streaming may still send during the close-to-main-thread handoff.
            com.github.retrooper.packetevents.PacketEvents.getAPI().getProtocolManager()
                    .removeUser(player.channel());
        } catch (Throwable error) {
            server.getLogger().severe("Disconnect cleanup failed while removing PacketEvents user for %s: %s",
                    player.getUsername(), error);
        }
    }

    private void forceRemoveFromPlayerManager(VibMC server) {
        try {
            Object manager = server.getPlayerManager();
            if (manager == null) return;
            java.util.UUID uuid = player.getUuid();
            String username = player.getUsername();
            java.lang.reflect.Field playersField = manager.getClass().getDeclaredField("players");
            playersField.setAccessible(true);
            Object playersObj = playersField.get(manager);
            // Remove only this instance: a concurrent relogin may already own the same key.
            if (uuid != null && playersObj instanceof java.util.Map<?, ?>) {
                ((java.util.Map<?, ?>) playersObj).remove(uuid, player);
            }
            java.lang.reflect.Field byNameField = manager.getClass().getDeclaredField("byName");
            byNameField.setAccessible(true);
            Object byNameObj = byNameField.get(manager);
            if (username != null && !username.isEmpty() && byNameObj instanceof java.util.Map<?, ?>) {
                ((java.util.Map<?, ?>) byNameObj).remove(username.toLowerCase(java.util.Locale.ROOT), player);
            }
        } catch (Throwable ignored) {
            // Best-effort fallback; primary cleanup already logged the severe error.
        }
    }
}
