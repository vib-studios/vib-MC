package net.vibmc.network.handler;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.server.ServerConfig;
import net.vibmc.server.VibMC;

public final class StatusHandler implements PacketHandler {
    public void processRequest(ServerPlayer connection) {
        connection.getUser().sendPacket(new com.github.retrooper.packetevents.wrapper.status.server.WrapperStatusServerResponse(buildStatusJson(connection)));
    }

    public void processPing(ServerPlayer connection, long payload) {
        connection.getUser().sendPacket(new com.github.retrooper.packetevents.wrapper.status.server.WrapperStatusServerPong(payload));
        connection.channel().eventLoop().schedule(() -> {
            if (connection.channel().isOpen()) {
                connection.channel().close();
            }
        }, 50L, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private String buildStatusJson(ServerPlayer connection) {
        VibMC server = VibMC.getInstance();
        ServerConfig config = server.getConfig();
        com.github.retrooper.packetevents.manager.server.ServerVersion serverVersion =
                net.vibmc.network.packetevents.PacketEventsRuntime.SERVER_VERSION;
        return "{\"version\":{\"name\":" + JsonText.quote(serverVersion.getReleaseName())
                + ",\"protocol\":" + serverVersion.getProtocolVersion() + "},"
                + "\"players\":{\"max\":" + config.maxPlayers() + ",\"online\":"
                + server.getPlayerManager().getOnlineCount() + ",\"sample\":[]},"
                + "\"previewsChat\":false,\"enforcesSecureChat\":false,"
                + "\"description\":{\"text\":" + JsonText.quote(config.motd()) + "}}";
    }
}
