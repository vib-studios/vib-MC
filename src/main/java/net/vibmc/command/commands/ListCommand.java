package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;

import java.util.Collection;

public class ListCommand extends Command {
    public ListCommand() {
        super("list", "List online players", "/list", null);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        Collection<ServerPlayer> players =
                VibMC.getInstance().getPlayerManager().getOnlinePlayers();
        if (players.isEmpty()) {
            sender.sendMessage(JsonText.component("§7There are no players online."));
            return true;
        }
        int maxPlayers = VibMC.getInstance().getConfig() == null ? players.size() : VibMC.getInstance().getConfig().maxPlayers();
        StringBuilder names = new StringBuilder();
        for (ServerPlayer player : players) {
            if (names.length() > 0) names.append("§7, ");
            names.append("§a").append(player.getUsername());
        }
        sender.sendMessage(JsonText.component("§7There are " + players.size() + " of a max of " + maxPlayers + " players online: " + names));
        return true;
    }
}
