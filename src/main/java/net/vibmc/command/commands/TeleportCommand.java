package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;

public class TeleportCommand extends Command {
    private static final int COORDINATE_LIMIT = 30_000_000;

    public TeleportCommand() {
        super("tp", "Teleport to a player or coordinates",
                "/tp <player> | /tp <x> <y> <z> | /tp <target> <player|x y z>", "vibmc.command.tp");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length == 1) {
            ServerPlayer target = VibMC.getInstance().getPlayerManager().getPlayer(args[0]);
            if (target == null) {
                sender.sendMessage(JsonText.component("§cPlayer not found."));
                return false;
            }
            if (!sender.isPlayer()) {
                sender.sendMessage(JsonText.component("§cOnly players can use this form."));
                return false;
            }
            teleportToPlayer(sender.getPlayer(), target);
            sender.sendMessage(JsonText.component("§aTeleported to " + target.getUsername() + "."));
            return true;
        }
        if (args.length == 2) {
            ServerPlayer target = VibMC.getInstance().getPlayerManager().getPlayer(args[0]);
            if (target == null) {
                sender.sendMessage(JsonText.component("§cPlayer not found."));
                return false;
            }
            ServerPlayer destination = VibMC.getInstance().getPlayerManager().getPlayer(args[1]);
            if (destination == null) {
                sender.sendMessage(JsonText.component("§cPlayer not found."));
                return false;
            }
            teleportToPlayer(target, destination);
            sender.sendMessage(JsonText.component("§aTeleported " + target.getUsername()
                    + " to " + destination.getUsername() + "."));
            return true;
        }
        if (args.length == 3) {
            if (!sender.isPlayer()) {
                sender.sendMessage(JsonText.component("§cOnly players can use this form."));
                return false;
            }
            double[] coordinates = parseCoordinates(sender, args, 0);
            if (coordinates == null) return false;
            sender.getPlayer().teleport(coordinates[0], coordinates[1], coordinates[2]);
            sender.sendMessage(JsonText.component("§aTeleported."));
            return true;
        }
        if (args.length == 4) {
            ServerPlayer target = VibMC.getInstance().getPlayerManager().getPlayer(args[0]);
            if (target == null) {
                sender.sendMessage(JsonText.component("§cPlayer not found."));
                return false;
            }
            double[] coordinates = parseCoordinates(sender, args, 1);
            if (coordinates == null) return false;
            target.teleport(coordinates[0], coordinates[1], coordinates[2]);
            sender.sendMessage(JsonText.component("§aTeleported " + target.getUsername() + "."));
            return true;
        }
        sender.sendMessage(JsonText.component("§cUsage: /tp <player> | /tp <x> <y> <z> | /tp <target> <player|x y z>"));
        return false;
    }

    private static void teleportToPlayer(ServerPlayer target, ServerPlayer destination) {
        double x = destination.getX();
        double y = destination.getY();
        double z = destination.getZ();
        float yaw = destination.getYaw();
        float pitch = destination.getPitch();
        if (target.getWorld() != destination.getWorld()) {
            if (target.getUser() != null) {
                VibMC.getInstance().getPlayerManager().transferPlayer(target, destination.getWorld(), x, y, z);
                target.setRotation(yaw, pitch);
                return;
            } else if (target.getWorld() != null) {
                target.getWorld().removeEntity(target);
                target.setWorld(destination.getWorld());
                destination.getWorld().addEntity(target);
            } else {
                target.setWorld(destination.getWorld());
            }
        }
        target.setRotation(yaw, pitch);
        target.teleport(x, y, z);
    }

    private static double[] parseCoordinates(CommandSender sender, String[] args, int offset) {
        try {
            double x = Double.parseDouble(args[offset]);
            double y = Double.parseDouble(args[offset + 1]);
            double z = Double.parseDouble(args[offset + 2]);
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) > COORDINATE_LIMIT || Math.abs(y) > COORDINATE_LIMIT
                    || Math.abs(z) > COORDINATE_LIMIT) {
                sender.sendMessage(JsonText.component("§cInvalid coordinates."));
                return null;
            }
            return new double[]{x, y, z};
        } catch (NumberFormatException e) {
            sender.sendMessage(JsonText.component("§cInvalid coordinates."));
            return null;
        }
    }
}
