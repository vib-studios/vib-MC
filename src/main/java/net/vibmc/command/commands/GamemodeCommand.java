package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.player.GameMode;
import net.vibmc.server.VibMC;

import java.util.Locale;

public class GamemodeCommand extends Command {
    public GamemodeCommand() {
        super("gamemode", "Change your game mode", "/gamemode <mode> [player]", "vibmc.command.gamemode");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(JsonText.component("§cUsage: /gamemode <mode> [player]"));
            return false;
        }
        GameMode mode = GameMode.fromName(args[0]);
        if (mode == null) {
            sender.sendMessage(JsonText.component("§cInvalid game mode. Use survival, creative, adventure or spectator."));
            return false;
        }
        ServerPlayer target;
        if (args.length >= 2) {
            target = VibMC.getInstance().getPlayerManager().getPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(JsonText.component("§cPlayer not found."));
                return false;
            }
        } else if (sender.isPlayer()) {
            target = sender.getPlayer();
        } else {
            sender.sendMessage(JsonText.component("§cUsage: /gamemode <mode> [player]"));
            return false;
        }
        target.setGameMode(mode);
        String modeName = mode.name().toLowerCase(Locale.ROOT);
        if (sender.isPlayer() && sender.getPlayer() == target) {
            sender.sendMessage(JsonText.component("§aYour game mode was set to " + modeName + "."));
        } else {
            target.sendMessage(JsonText.component("§aYour game mode was set to " + modeName + "."));
            sender.sendMessage(JsonText.component("§aSet " + target.getUsername() + "'s game mode to " + modeName + "."));
        }
        return true;
    }
}
