package net.vibmc.command.commands;

import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.Mob;
import net.vibmc.entity.mob.MobType;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;

import java.util.ArrayList;
import java.util.List;

/** Spawns a mob in front of a player, mainly for testing and for boss encounters. */
public final class SpawnMobCommand extends Command {
    public SpawnMobCommand() {
        super("spawnmob", "Spawn a mob near a player", "/spawnmob <type> [player]",
                "vibmc.command.spawnmob");
    }

    @Override
    public boolean execute(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(JsonText.component("§cUsage: /spawnmob <type> [player]"));
            return false;
        }
        MobType type = MobType.byName(args[0]);
        if (type == null) {
            List<String> names = new ArrayList<>();
            for (MobType candidate : MobType.values()) names.add(candidate.name().toLowerCase(java.util.Locale.ROOT));
            sender.sendMessage(JsonText.component("§cUnknown mob. Use: " + String.join(", ", names)));
            return false;
        }
        ServerPlayer target = args.length > 1
                ? VibMC.getInstance().getPlayerManager().getPlayer(args[1])
                : (sender.isPlayer() ? sender.getPlayer() : null);
        if (target == null || !target.isInWorld()) {
            sender.sendMessage(JsonText.component("§cPlayer must be specified and online."));
            return false;
        }
        World world = target.getWorld();
        if (world == null) {
            sender.sendMessage(JsonText.component("§cThat player is not in a world."));
            return false;
        }

        Mob mob;
        if (type == MobType.ENDER_DRAGON) {
            if (world.environment() != WorldEnvironment.END) {
                sender.sendMessage(JsonText.component("§cThe Ender Dragon can only be spawned in the End."));
                return false;
            }
            mob = VibMC.getInstance().getMobManager().spawnEnderDragon(world);
        } else {
            double angle = Math.toRadians(target.getYaw());
            int x = (int) Math.floor(target.getX() - Math.sin(angle) * 3.0);
            int z = (int) Math.floor(target.getZ() + Math.cos(angle) * 3.0);
            int y = world.findSafeSpawnY(x, z);
            mob = VibMC.getInstance().getMobManager().spawn(world, type, x + 0.5, y, z + 0.5);
        }
        if (mob == null) {
            sender.sendMessage(JsonText.component("§cCould not spawn that mob."));
            return false;
        }
        sender.sendMessage(JsonText.component("§aSpawned " + type.displayName() + "."));
        return true;
    }
}
