package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.network.JsonText;
import net.vibmc.network.packetevents.PacketEventsRuntime;

/** Vanilla-style /version info command. */
public final class VersionCommand extends Command {
    public VersionCommand() {
        super("version", "Show the server version", "/version", null);
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        sender.sendMessage(JsonText.component("§aThis server is vib-MC " + versionText() + "."));
        return true;
    }

    static String versionText() {
        return PacketEventsRuntime.SERVER_VERSION.getReleaseName();
    }
}
