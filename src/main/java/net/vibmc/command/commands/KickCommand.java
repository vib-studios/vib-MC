package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;

public final class KickCommand extends Command {
    public KickCommand(){super("kick","Disconnect a player","/kick <player> [reason]","vibmc.command.kick");}
    @Override public boolean wantsRawArgs() { return true; }
    @Override public boolean execute(CommandSender sender,String[] args){
        if(args.length<1){sender.sendMessage(JsonText.component("§cUsage: /kick <player> [reason]"));return false;}
        String raw = args[0];
        int split = -1;
        for (int i = 0; i < raw.length(); i++) {
            if (Character.isWhitespace(raw.charAt(i))) { split = i; break; }
        }
        String targetName = split < 0 ? raw : raw.substring(0, split);
        String reason = split < 0 ? "" : raw.substring(split).trim();
        ServerPlayer target=VibMC.getInstance().getPlayerManager().getPlayer(targetName);
        if(target==null){sender.sendMessage(JsonText.component("§cNo player was found."));return false;}
        String message=reason.isEmpty()?"Kicked by an operator":reason;
        target.disconnect(message);
        sender.sendMessage(JsonText.component("§aKicked "+target.getUsername()+": "+message));
        return true;
    }
}
