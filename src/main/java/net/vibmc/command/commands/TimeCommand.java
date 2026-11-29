package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;
import net.vibmc.world.World;

import java.util.Locale;

public class TimeCommand extends Command {
    public TimeCommand() {
        super("time", "Query, set or add to the world time", "/time query <day|daytime|gametime> | /time set <day|night|noon|midnight|ticks> | /time add <ticks>", "vibmc.command.time");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(JsonText.component("§cUsage: /time query <day|daytime|gametime> | /time set <day|night|noon|midnight|ticks> | /time add <ticks>"));
            return false;
        }
        World world = sender.isPlayer() && sender.getPlayer().getWorld() != null
                ? sender.getPlayer().getWorld()
                : VibMC.getInstance().getWorldManager().getMainWorld();
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "query": {
                long value;
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "daytime":
                        value = world.getDayTime();
                        break;
                    case "gametime":
                        value = world.getWorldTime();
                        break;
                    case "day":
                        value = world.getDayTime() / 24000L;
                        break;
                    default:
                        sender.sendMessage(JsonText.component("§cUsage: /time query <day|daytime|gametime>"));
                        return false;
                }
                sender.sendMessage(JsonText.component("§aThe time is " + value));
                return true;
            }
            case "set": {
                long time;
                switch (args[1].toLowerCase(Locale.ROOT)) {
                    case "day":
                        time = 1000;
                        break;
                    case "noon":
                        time = 6000;
                        break;
                    case "night":
                        time = 13000;
                        break;
                    case "midnight":
                        time = 18000;
                        break;
                    default:
                        try {
                            time = Long.parseLong(args[1]);
                        } catch (NumberFormatException e) {
                            sender.sendMessage(JsonText.component("§cInvalid time value."));
                            return false;
                        }
                        break;
                }
                if (time < 0) { sender.sendMessage(JsonText.component("§cTime cannot be negative.")); return false; }
                world.setTimeOfDay(time);
                VibMC.getInstance().getPlayerManager().broadcastWorldTime(world);
                sender.sendMessage(JsonText.component("§aTime set to " + time + "."));
                return true;
            }
            case "add": {
                try {
                    long amount = Long.parseLong(args[1]);
                    if (amount == Long.MIN_VALUE) {
                        sender.sendMessage(JsonText.component("§cTime value is out of range."));
                        return false;
                    }
                    world.addTime(amount);
                    VibMC.getInstance().getPlayerManager().broadcastWorldTime(world);
                    sender.sendMessage(JsonText.component("§aAdded " + amount + " ticks to the time."));
                    return true;
                } catch (NumberFormatException e) {
                    sender.sendMessage(JsonText.component("§cInvalid time value."));
                    return false;
                }
            }
            default:
                sender.sendMessage(JsonText.component("§cUsage: /time query <day|daytime|gametime> | /time set <day|night|noon|midnight|ticks> | /time add <ticks>"));
                return false;
        }
    }
}
