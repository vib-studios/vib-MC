package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;
import net.vibmc.world.World;

import java.util.Locale;

public class WeatherCommand extends Command {
    public WeatherCommand() {
        super("weather", "Set the weather", "/weather <clear|rain|thunder>", "vibmc.command.weather");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(JsonText.component("§cUsage: /weather <clear|rain|thunder>"));
            return false;
        }
        String weather = args[0].toLowerCase(Locale.ROOT);
        switch (weather) {
            case "clear":
            case "rain":
            case "thunder":
                World world = sender.isPlayer() && sender.getPlayer().getWorld() != null
                        ? sender.getPlayer().getWorld()
                        : VibMC.getInstance().getWorldManager().getMainWorld();
                world.weatherSystem().setWeather(weather);
                VibMC.getInstance().getPlayerManager().broadcastWeather(world, weather);
                sender.sendMessage(JsonText.component("§aWeather set to " + weather + "."));
                return true;
            default:
                sender.sendMessage(JsonText.component("§cInvalid weather. Use clear, rain or thunder."));
                return false;
        }
    }
}
