package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;
import net.vibmc.world.WorldManager;

public class SaveAllCommand extends Command {
    public SaveAllCommand() {
        super("save-all", "Save the world", "/save-all", "vibmc.command.save");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        WorldManager.SaveResult saved = VibMC.getInstance().getWorldManager().saveAll();
        int players = VibMC.getInstance().getPlayerManager().saveAllPlayers();
        sender.sendMessage(JsonText.component("§aSaved " + saved.chunks() + " chunk(s), "
                + saved.entities() + " entity/ies, and " + players + " player(s)."));
        return true;
    }
}
