package net.vibmc.command;

import net.vibmc.command.commands.*;
import net.vibmc.network.JsonText;
import net.vibmc.permission.PermissionManager;
import net.vibmc.server.VibMC;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Scanner;

public final class CommandManager {
    private final Map<String, Command> commands;
    private Thread consoleThread;

    @SuppressWarnings("this-escape")
    public CommandManager() {
        this.commands = new LinkedHashMap<>();
        registerDefaults();
    }

    private void registerDefaults() {
        register(new HelpCommand());
        register(new VersionCommand());
        register(new MeCommand());
        register(new TeleportCommand());
        register(new GamemodeCommand());
        register(new TimeCommand());
        register(new WeatherCommand());
        register(new GiveCommand());
        register(new KillCommand());
        register(new SayCommand());
        register(new SeedCommand());
        register(new SaveAllCommand());
        register(new SaveOnCommand());
        register(new SaveOffCommand());
        register(new StopCommand());
        register(new ListCommand());
        register(new OpCommand());
        register(new DeopCommand());
        register(new KickCommand());
        register(new DimensionCommand());
        register(new SpawnMobCommand());
    }

    public void register(Command command) {
        if (command == null) {
            throw new IllegalArgumentException("command cannot be null");
        }
        commands.put(command.getName().toLowerCase(Locale.ROOT), command);
        VibMC.getInstance().getLogger().debug("Registered command: /%s", command.getName());
    }

    public void registerCommand(Command command) {
        register(command);
    }

    public boolean execute(CommandSender sender, String input) {
        if (input == null || input.trim().isEmpty()) return false;

        String trimmed = input.trim();
        int split = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) { split = i; break; }
        }
        String commandName = (split < 0 ? trimmed : trimmed.substring(0, split)).toLowerCase(Locale.ROOT);
        if (commandName.startsWith("/")) commandName = commandName.substring(1);
        Command command = commands.get(commandName);
        if (command == null) {
            sender.sendMessage(JsonText.component("§cUnknown command. Use /help for a list of commands."));
            return false;
        }
        String argTail = split < 0 ? "" : trimmed.substring(split).trim();
        String[] args;
        if (argTail.isEmpty()) args = new String[0];
        else if (command.wantsRawArgs()) args = new String[]{argTail};
        else args = argTail.split("\\s+");

        if (!canExecute(sender, command)) {
            sender.sendMessage(JsonText.component("§cYou don't have permission to use this command."));
            return false;
        }

        try {
            return command.execute(sender, args, argTail);
        } catch (RuntimeException e) {
            VibMC.getInstance().getLogger().warn("Command /%s failed for %s: %s", commandName, sender.getName(), e);
            sender.sendMessage(JsonText.component("§cAn internal error occurred while executing this command."));
            return false;
        }
    }

    public void startConsole() {
        consoleThread = new Thread(() -> {
            try (Scanner scanner = new Scanner(System.in)) {
                while (VibMC.getInstance().isRunning() && scanner.hasNextLine()) {
                    String input = scanner.nextLine();
                    if (input == null) break;
                    CommandSender console = new CommandSender("CONSOLE");
                    String commandLine = input;
                    if (!VibMC.getInstance().executeOnMainThread(
                            () -> execute(console, commandLine))) {
                        VibMC.getInstance().getLogger().warn("Console command rejected: main-thread queue is full");
                    }
                }
            } catch (RuntimeException e) {
                if (VibMC.getInstance().isRunning()) {
                    VibMC.getInstance().getLogger().warn("Console input stopped: %s", e);
                }
            }
        }, "Console");
        consoleThread.setDaemon(true);
        consoleThread.start();
    }

    public boolean canExecute(CommandSender sender, Command command) {
        if (sender == null || command == null) {
            return false;
        }
        String permission = command.getPermission();
        if (!sender.isPlayer() || permission == null || permission.isEmpty()) {
            return true;
        }
        if (VibMC.getInstance().getOperatorManager().isOperator(sender.getPlayer().getUuid())) {
            return true;
        }
        PermissionManager permissionManager = VibMC.getInstance().getPluginManager().getPermissionManager();
        return permissionManager.hasPermission(sender.getPlayer(), permission);
    }

    public Command getCommand(String name) {
        return name == null ? null : commands.get(name.toLowerCase(Locale.ROOT));
    }

    public Map<String, Command> getCommands() {
        return Collections.unmodifiableMap(commands);
    }
}
