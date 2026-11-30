package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;

/** Vanilla-style /me emote broadcast. */
public final class MeCommand extends Command {
    public MeCommand() {
        super("me", "Describe an action in chat", "/me <message>", null);
    }

    @Override
    public boolean wantsRawArgs() { return true; }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        String action = rawAction(args);
        if (action.isEmpty()) {
            sender.sendMessage(JsonText.component("§cUsage: /me <message>"));
            return false;
        }
        String message = formatMessage(sender.getName(), action);
        VibMC.getInstance().getPlayerManager().broadcastMessage(JsonText.component(message));
        if (!sender.isPlayer()) {
            sender.sendMessage(JsonText.component(message));
        }
        return true;
    }

    static String rawAction(String[] args) {
        if (args == null || args.length == 0) return "";
        if (args.length == 1) return args[0];
        StringBuilder action = new StringBuilder();
        for (String arg : args) {
            if (action.length() > 0) action.append(' ');
            action.append(arg);
        }
        return action.toString();
    }

    static String formatMessage(String sender, String action) {
        return "* " + sender + " " + action;
    }
}
