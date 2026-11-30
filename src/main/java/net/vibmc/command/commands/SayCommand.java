package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.server.VibMC;
import net.vibmc.network.JsonText;

public class SayCommand extends Command {
    public SayCommand() {
        super("say", "Broadcast a message to all players", "/say <message>", "vibmc.command.say");
    }

    @Override
    public boolean wantsRawArgs() { return true; }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        String message = rawMessage(args);
        if (message.isEmpty()) {
            sender.sendMessage(JsonText.component("§cUsage: /say <message>"));
            return false;
        }
        String component = JsonText.component("§7[" + sender.getName() + "] " + message);
        VibMC.getInstance().getPlayerManager().broadcastMessage(component);
        if (!sender.isPlayer()) {
            sender.sendMessage(component);
        }
        return true;
    }

    static String rawMessage(String[] args) {
        if (args == null || args.length == 0) return "";
        if (args.length == 1) return args[0];
        StringBuilder message = new StringBuilder();
        for (String arg : args) {
            if (message.length() > 0) message.append(' ');
            message.append(arg);
        }
        return message.toString();
    }
}
