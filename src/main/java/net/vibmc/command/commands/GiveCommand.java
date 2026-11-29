package net.vibmc.command.commands;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import net.vibmc.command.Command;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.network.JsonText;
import net.vibmc.server.VibMC;
import net.vibmc.world.World;

import java.util.Locale;

public final class GiveCommand extends Command {
    public GiveCommand(){super("give","Give an item to a player","/give <player> <item> [amount]","vibmc.command.give");}
    @Override public boolean execute(CommandSender sender,String[] args){
        if(args.length<2){sender.sendMessage(JsonText.component("§cUsage: /give <player> <item> [amount]"));return false;}
        ServerPlayer target=VibMC.getInstance().getPlayerManager().getPlayer(args[0]);if(target==null){sender.sendMessage(JsonText.component("§cPlayer not found."));return false;}
        String name=args[1].toLowerCase(Locale.ROOT);if(!name.contains(":"))name="minecraft:"+name;
        ItemType type=ItemTypes.getByName(name);
        if(type==null||type==ItemTypes.AIR){sender.sendMessage(JsonText.component("§cUnknown item: "+args[1]));return false;}
        int amount=1;if(args.length>=3)try{amount=Integer.parseInt(args[2]);}catch(NumberFormatException e){sender.sendMessage(JsonText.component("§cInvalid amount."));return false;}
        int maxStack = Math.max(1, type.getMaxAmount());
        int maxGive = 36 * maxStack;
        if (amount < 1 || amount > maxGive) { sender.sendMessage(JsonText.component("§cAmount must be between 1 and " + maxGive + ".")); return false; }
        ItemStack stack = ItemStack.builder().type(type).amount(amount).build();
        int leftover = target.getInventory().addItem(stack);
        int dropped = 0;
        if (leftover > 0) {
            World world = target.getWorld();
            if (world != null) {
                int toDrop = leftover;
                while (toDrop > 0) {
                    int dropAmount = Math.min(maxStack, toDrop);
                    ItemEntity item = new ItemEntity(world,
                            ItemStack.builder().type(type).amount(dropAmount).build(),
                            target.getX(), target.getY() + 0.5, target.getZ(), target.getUuid());
                    world.addEntity(item);
                    ItemEntity.spawnToViewers(item);
                    toDrop -= dropAmount;
                    dropped += dropAmount;
                }
            }
        }
        int given = amount - leftover;
        if (given > 0) target.sendInventory();
        if (dropped > 0) {
            sender.sendMessage(JsonText.component("§eGave "+given+" "+type.getName()+" to "+target.getUsername()
                    +"; "+dropped+" dropped at their feet (inventory full)."));
        } else if (leftover > 0) {
            sender.sendMessage(JsonText.component("§eGave "+given+" "+type.getName()+" to "+target.getUsername()
                    +"; "+leftover+" could not fit."));
        } else {
            sender.sendMessage(JsonText.component("§aGave "+amount+" "+type.getName()+" to "+target.getUsername()+"."));
        }
        return true;
    }
}
