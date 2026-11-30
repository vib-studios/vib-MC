package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import net.vibmc.crafting.Smelting;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.inventory.Inventory;
import net.vibmc.server.VibMC;

/**
 * A furnace block entity: three slots, a fuel timer, and a cook timer. Ticked by the world it
 * lives in, and it pushes its two progress bars to anyone with the window open.
 */
public final class Furnace {
    public static final int INPUT = 0, FUEL = 1, OUTPUT = 2;
    /** Ticks to smelt one item, matching vanilla. */
    private static final int COOK_TIME = 200;

    private final Inventory slots = new Inventory("Furnace", 3);
    private int burnTime;
    private int burnTimeTotal;
    private int cookTime;

    public Inventory slots() { return slots; }
    public int burnTime() { return burnTime; }
    public int burnTimeTotal() { return burnTimeTotal; }
    public int cookTime() { return cookTime; }

    public void restoreState(int burnTime, int burnTimeTotal, int cookTime) {
        this.burnTime = Math.max(0, burnTime);
        this.burnTimeTotal = Math.max(0, burnTimeTotal);
        this.cookTime = Math.max(0, Math.min(COOK_TIME, cookTime));
    }

    /** One tick of burning and cooking. Returns true when anything visible changed. */
    boolean tick(World world, long position) {
        boolean changed = false;
        boolean slotsChanged = false;
        if (burnTime > 0) {
            burnTime--;
            changed = true;
        }
        ItemStack input = slots.getSlot(INPUT);
        ItemStack result = Smelting.result(input);
        boolean canCook = !result.isEmpty() && fits(result);

        if (burnTime == 0 && canCook) {
            ItemStack fuelStack = slots.getSlot(FUEL);
            int fuelTicks = Smelting.burnTime(fuelStack);
            if (fuelTicks > 0) {
                burnTime = fuelTicks;
                burnTimeTotal = fuelTicks;
                com.github.retrooper.packetevents.protocol.item.type.ItemType fuelType = fuelStack.getType();
                slots.removeItem(FUEL, 1);
                if (fuelType == com.github.retrooper.packetevents.protocol.item.type.ItemTypes.LAVA_BUCKET) {
                    slots.setSlot(FUEL, ItemStack.builder()
                            .type(com.github.retrooper.packetevents.protocol.item.type.ItemTypes.BUCKET)
                            .amount(1)
                            .version(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_12_2)
                            .build());
                }
                changed = true;
                slotsChanged = true;
            }
        }
        if (burnTime > 0 && canCook) {
            if (++cookTime >= COOK_TIME) {
                cookTime = 0;
                smelt(result);
                slotsChanged = true;
            }
            changed = true;
        } else if (cookTime > 0) {
            // Vanilla: lit furnace with no valid smelt resets progress immediately;
            // an unlit furnace winds it down gradually.
            cookTime = burnTime > 0 ? 0 : Math.max(0, cookTime - 2);
            changed = true;
        }
        if (changed) broadcastProgress(world, position, slotsChanged);
        return changed;
    }

    private boolean fits(ItemStack result) {
        ItemStack output = slots.getSlot(OUTPUT);
        if (output.isEmpty()) return true;
        return output.getType() == result.getType()
                && output.getAmount() + result.getAmount() <= output.getType().getMaxAmount();
    }

    private void smelt(ItemStack result) {
        ItemStack output = slots.getSlot(OUTPUT);
        if (output.isEmpty()) {
            slots.setSlot(OUTPUT, result);
        } else {
            ItemStack merged = output.copy();
            merged.setAmount(output.getAmount() + result.getAmount());
            slots.setSlot(OUTPUT, merged);
        }
        slots.removeItem(INPUT, 1);
    }

    /** Window properties 0-3 drive the flame and arrow the client draws. */
    private void broadcastProgress(World world, long position, boolean slotsChanged) {
        VibMC server = VibMC.getInstance();
        Iterable<ServerPlayer> players;
        if (server != null) {
            players = server.getPlayerManager().getOnlinePlayers();
        } else {
            java.util.List<ServerPlayer> viewers = new java.util.ArrayList<ServerPlayer>();
            for (net.vibmc.entity.Entity entity : world.getEntities()) {
                if (entity instanceof ServerPlayer) viewers.add((ServerPlayer) entity);
            }
            players = viewers;
        }
        ServerPlayer refreshViewer = null;
        net.vibmc.inventory.WindowSession refreshWindow = null;
        for (ServerPlayer player : players) {
            net.vibmc.inventory.WindowSession window = player.getOpenWindow();
            if (window == null || player.getWorld() != world) continue;
            if (window.type() != net.vibmc.inventory.WindowSession.Type.FURNACE) continue;
            if (window.blockPosition() != position) continue;
            sendProgress(player, window.windowId());
            if (slotsChanged && refreshViewer == null) {
                refreshViewer = player;
                refreshWindow = window;
            }
        }
        // The item slots only move when fuel is consumed or an item finishes smelting;
        // resending the whole window every tick would be pure waste.
        if (slotsChanged && refreshViewer != null) {
            net.vibmc.inventory.WindowService.refresh(refreshViewer);
            net.vibmc.inventory.WindowService.refreshSharedViewers(refreshViewer, refreshWindow);
        }
    }

    /** Pushes the current flame and arrow values to one viewer, including when opening the GUI. */
    public void sendProgress(ServerPlayer player, int windowId) {
        sendProperty(player, windowId, 0, burnTime);
        sendProperty(player, windowId, 1, burnTimeTotal);
        sendProperty(player, windowId, 2, cookTime);
        sendProperty(player, windowId, 3, COOK_TIME);
    }

    private static void sendProperty(ServerPlayer player, int windowId, int property, int value) {
        if (player.getUser() == null) return;
        player.getUser().sendPacket(
                new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowProperty(
                        windowId, property, value));
    }
}
