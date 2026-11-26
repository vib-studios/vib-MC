package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow.WindowClickType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.Effects;
import net.vibmc.world.Furnace;
import net.vibmc.world.World;
import net.vibmc.crafting.CraftingGrid;
import net.vibmc.crafting.Smelting;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Container windows and the clicks inside them.
 *
 * The server is authoritative and resynchronises the whole window after every click rather than
 * trusting the client's predicted state. The resync carries an incrementing state id so modern
 * clients accept it, which also makes drag painting, double-click collection, dropping items and
 * recipe-book style quick actions safe to implement without client-side guesses.
 */
public final class WindowService {
    /** Window 0 is always the player's own inventory. */
    private static final int PLAYER_WINDOW = 0;
    /** Cursor slot in Set Slot, per the vanilla protocol. */
    private static final int CARRIED_SLOT = -1;
    /** Clicking outside any slot, used for dropping items and starting/ending drags. */
    private static final int OUTSIDE_SLOT = -999;
    /** Offhand swap (F) in a SWAP click. */
    private static final int OFFHAND_SWAP = 40;

    private static final int DRAG_LEFT = 0, DRAG_RIGHT = 1, DRAG_MIDDLE = 2;
    private static final Map<ServerPlayer, DragState> DRAGS = new WeakHashMap<ServerPlayer, DragState>();

    private WindowService() {}

    private static final class DragState {
        private final int type;
        private final Set<Integer> slots = new HashSet<Integer>();

        private DragState(int type) { this.type = type; }
    }

    public static void open(ServerPlayer player, WindowSession session) {
        if (player.getUser() == null) return;
        player.setOpenWindow(session);
        player.nextInventoryStateId();
        net.kyori.adventure.text.Component title = net.kyori.adventure.text.Component.text(session.type().title());
        // The wrapper encodes with the configured *server* version, not the client's version.
        // Choosing the constructor from the client version would leave the legacy fields null
        // on this 1.12.2 server, so ViaVersion would see an unknown window type and fall back
        // to a generic container instead of the native crafting/furnace screen.
        boolean modern = com.github.retrooper.packetevents.PacketEvents.getAPI()
                .getServerManager().getVersion().isNewerThanOrEquals(
                        com.github.retrooper.packetevents.manager.server.ServerVersion.V_1_14);
        player.getUser().sendPacket(modern
                ? new WrapperPlayServerOpenWindow(session.windowId(),
                        session.type().modernType(player.getUser().getClientVersion()), title)
                : new WrapperPlayServerOpenWindow(session.windowId(), session.type().legacyId(), title,
                        session.type().legacySlotCount(), 0));
        refresh(player);
    }

    /** Closes whatever is open, returning the cursor and any 2x2 grid contents. */
    public static void close(ServerPlayer player, boolean tellClient) {
        WindowSession session = player.getOpenWindow();
        returnToInventory(player, player.getCarriedItem());
        player.setCarriedItem(ItemStack.EMPTY);
        DRAGS.remove(player);
        if (session != null) {
            if (session.type() == WindowSession.Type.CHEST) {
                Effects.sound(player.getWorld(), player.getX(), player.getY(), player.getZ(),
                        Sounds.BLOCK_CHEST_CLOSE, SoundCategory.BLOCK, 0.5f, 1.0f);
            }
            // A workbench keeps its 3x3 contents in the world's block entity, so closing the
            // window must not empty them into the player's inventory as the 2x2 grid does.
            player.setOpenWindow(null);
        }
        // The player's own 2x2 grid empties on close too, exactly like vanilla.
        for (ItemStack leftover : player.getCrafting().clearAndCollect()) returnToInventory(player, leftover);
        player.nextInventoryStateId();
        if (tellClient && player.getUser() != null) {
            player.getUser().sendPacket(new WrapperPlayServerCloseWindow(
                    session == null ? PLAYER_WINDOW : session.windowId()));
        }
        refresh(player);
    }

    private static void returnToInventory(ServerPlayer player, ItemStack item) {
        if (item == null || item.isEmpty()) return;
        player.getInventory().addItem(item);
    }

    public static void click(ServerPlayer player, int windowId, int slot, int button, WindowClickType type) {
        click(player, windowId, slot, button, type, -1, -1);
    }

    public static void click(ServerPlayer player, int windowId, int slot, int button,
                             WindowClickType type, int actionNumber) {
        click(player, windowId, slot, button, type, actionNumber, -1);
    }

    /**
     * Applies a click and resynchronises.
     *
     * Clients from 1.17.1 send the last state id the server gave them; a mismatch means the
     * client's inventory is already out of date, so the click is discarded and a fresh full
     * window is sent. Older clients instead wait for a transaction confirmation, which has to
     * be answered even when the click is rejected or the inventory is desynchronised.
     */
    public static void click(ServerPlayer player, int windowId, int slot, int button,
                             WindowClickType type, int actionNumber, int clientStateId) {
        boolean stale = usesStateId(player) && clientStateId >= 0
                && clientStateId != player.inventoryStateId();
        try {
            player.nextInventoryStateId();
            if (!stale) apply(player, windowId, slot, button, type);
        } finally {
            confirm(player, windowId, actionNumber);
            refresh(player);
        }
    }

    private static boolean usesStateId(ServerPlayer player) {
        return player.getUser() == null || player.getUser().getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_17_1);
    }

    /** Answers the client's transaction so its inventory stops waiting on us. */
    private static void confirm(ServerPlayer player, int windowId, int actionNumber) {
        if (player.getUser() == null || actionNumber < 0) return;
        if (player.getUser().getClientVersion().isNewerThanOrEquals(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_17)) return;
        player.getUser().sendPacket(new com.github.retrooper.packetevents.wrapper.play.server
                .WrapperPlayServerWindowConfirmation(windowId, (short) actionNumber, true));
    }

    private static void apply(ServerPlayer player, int windowId, int slot, int button, WindowClickType type) {
        WindowSession session = player.getOpenWindow();
        // A client only clicks its own inventory when no container is open. If the server
        // still thinks one is, the Close Window packet was lost and the player's inventory
        // would be unusable until they reopened something; treat the click as the close.
        if (windowId == PLAYER_WINDOW && session != null) {
            close(player, false);
            session = null;
        }
        int expected = session == null ? PLAYER_WINDOW : session.windowId();
        if (windowId != expected) return;

        if (type != WindowClickType.QUICK_CRAFT) DRAGS.remove(player);
        if (slot == OUTSIDE_SLOT) {
            if (type == WindowClickType.PICKUP || type == WindowClickType.THROW) {
                dropCarried(player, button == 1 ? 1 : Integer.MAX_VALUE);
            } else if (type == WindowClickType.QUICK_CRAFT) {
                quickCraft(player, session, slot, button);
            }
            return;
        }
        int size = session == null ? 46 : session.size();
        if (slot < 0 || slot >= size) return;

        switch (type) {
            case PICKUP:
                pickup(player, session, slot, button);
                break;
            case QUICK_MOVE:
                quickMove(player, session, slot);
                break;
            case SWAP:
                swap(player, session, slot, button);
                break;
            case CLONE:
                if (player.getGameModeEnum() == GameMode.CREATIVE && player.getCarriedItem().isEmpty()) {
                    ItemStack clicked = get(player, session, slot);
                    if (!clicked.isEmpty()) {
                        ItemStack copy = clicked.copy();
                        copy.setAmount(copy.getType().getMaxAmount());
                        player.setCarriedItem(copy);
                    }
                }
                break;
            case THROW:
                dropSlot(player, session, slot, button == 0 ? 1 : Integer.MAX_VALUE);
                break;
            case QUICK_CRAFT:
                quickCraft(player, session, slot, button);
                break;
            case PICKUP_ALL:
                pickupAll(player, session, slot);
                break;
            default:
                break;
        }
    }

    /** Left click swaps or merges the whole stack; right click splits or places one. */
    private static void pickup(ServerPlayer player, WindowSession session, int slot, int button) {
        ItemStack carried = player.getCarriedItem();
        ItemStack clicked = get(player, session, slot);
        boolean resultSlot = isResultSlot(session, slot);

        if (resultSlot) {
            if (clicked.isEmpty()) return;
            if (!carried.isEmpty() && (carried.getType() != clicked.getType()
                    || carried.getAmount() + clicked.getAmount() > carried.getType().getMaxAmount())) return;
            ItemStack taken = clicked.copy();
            if (!carried.isEmpty()) taken.setAmount(carried.getAmount() + clicked.getAmount());
            player.setCarriedItem(taken);
            if (isCraftingResult(session, slot)) {
                craftingGrid(player, session).consumeIngredients();
            } else {
                set(player, session, slot, ItemStack.EMPTY);
            }
            Effects.soundTo(player, Sounds.ENTITY_ITEM_PICKUP, SoundCategory.PLAYER, 0.3f, 1.6f);
            return;
        }

        if (button == 1) {
            if (carried.isEmpty()) {
                if (clicked.isEmpty()) return;
                int half = (clicked.getAmount() + 1) / 2;
                ItemStack taken = clicked.copy();
                taken.setAmount(half);
                ItemStack left = clicked.copy();
                left.setAmount(clicked.getAmount() - half);
                player.setCarriedItem(taken);
                set(player, session, slot, left.getAmount() <= 0 ? ItemStack.EMPTY : left);
                return;
            }
            if (clicked.isEmpty() || sameKind(clicked, carried)) {
                int existing = clicked.isEmpty() ? 0 : clicked.getAmount();
                if (existing + 1 > carried.getType().getMaxAmount()) return;
                ItemStack placed = carried.copy();
                placed.setAmount(existing + 1);
                if (!accepts(player, session, slot, placed)) return;
                set(player, session, slot, placed);
                ItemStack remaining = carried.copy();
                remaining.setAmount(carried.getAmount() - 1);
                player.setCarriedItem(remaining.getAmount() <= 0 ? ItemStack.EMPTY : remaining);
            }
            return;
        }

        if (carried.isEmpty()) {
            player.setCarriedItem(clicked);
            set(player, session, slot, ItemStack.EMPTY);
            return;
        }
        if (!clicked.isEmpty() && sameKind(clicked, carried)) {
            int room = clicked.getType().getMaxAmount() - clicked.getAmount();
            int moved = Math.min(room, carried.getAmount());
            if (moved <= 0) return;
            ItemStack merged = clicked.copy();
            merged.setAmount(clicked.getAmount() + moved);
            set(player, session, slot, merged);
            ItemStack remaining = carried.copy();
            remaining.setAmount(carried.getAmount() - moved);
            player.setCarriedItem(remaining.getAmount() <= 0 ? ItemStack.EMPTY : remaining);
            return;
        }
        if (!accepts(player, session, slot, carried)) return;
        set(player, session, slot, carried);
        player.setCarriedItem(clicked);
    }

    /** Shift-click: move a stack between the container half and the player half. */
    private static void quickMove(ServerPlayer player, WindowSession session, int slot) {
        ItemStack moving = get(player, session, slot);
        if (moving.isEmpty()) return;
        if (isResultSlot(session, slot)) {
            // addItem stores whatever fits, so a partial fit used to hand out free items
            // without consuming the ingredients.
            if (isCraftingResult(session, slot)
                    && roomFor(player.getInventory(), moving) < moving.getAmount()) return;
            int leftover = player.getInventory().addItem(moving);
            if (leftover == moving.getAmount()) return;
            if (isCraftingResult(session, slot)) {
                craftingGrid(player, session).consumeIngredients();
            } else if (leftover <= 0) {
                set(player, session, slot, ItemStack.EMPTY);
            } else {
                ItemStack remaining = moving.copy();
                remaining.setAmount(leftover);
                set(player, session, slot, remaining);
            }
            return;
        }
        int top = session == null ? 46 : session.type().topSize();
        boolean fromTop = session == null ? slot < 9 || slot == 45 : slot < top;
        int leftover = fromTop
                ? player.getInventory().addItem(moving)
                : insertIntoTop(player, session, moving, slot);
        if (leftover == moving.getAmount()) return;
        if (leftover <= 0) {
            set(player, session, slot, ItemStack.EMPTY);
        } else {
            ItemStack remaining = moving.copy();
            remaining.setAmount(leftover);
            set(player, session, slot, remaining);
        }
    }

    /** Fills the container half (or, in the player window, the armour slots) with a stack. */
    private static int insertIntoTop(ServerPlayer player, WindowSession session, ItemStack moving, int slot) {
        if (session == null) {
            int armorSlot = Armor.slotFor(moving);
            if (armorSlot >= 0 && player.getArmorPiece(armorSlot).isEmpty()) {
                player.setArmorPiece(armorSlot, moving);
                return 0;
            }
            return moving.getAmount();
        }
        if (session.type() == WindowSession.Type.CRAFTING_TABLE) return insertIntoCraftingGrid(session, moving);
        if (session.type() == WindowSession.Type.FURNACE) return insertIntoFurnace(session, moving, slot);
        return session.container().addItem(moving);
    }

    /** Shift-clicking a stack into a workbench places it in the first free crafting slot. */
    private static int insertIntoCraftingGrid(WindowSession session, ItemStack moving) {
        CraftingGrid grid = session.grid();
        if (grid == null) return moving.getAmount();
        for (int index = 0; index < grid.size(); index++) {
            ItemStack existing = grid.getSlot(index);
            if (existing.isEmpty()) {
                grid.setSlot(index, moving.copy());
                return 0;
            }
            if (sameKind(existing, moving)) {
                int room = existing.getType().getMaxAmount() - existing.getAmount();
                if (room > 0) {
                    int moved = Math.min(room, moving.getAmount());
                    ItemStack merged = existing.copy();
                    merged.setAmount(existing.getAmount() + moved);
                    grid.setSlot(index, merged);
                    return moving.getAmount() - moved;
                }
            }
        }
        return moving.getAmount();
    }

    /** Furnace shift-clicking follows vanilla: ingredients, fuel and output have separate routes. */
    private static int insertIntoFurnace(WindowSession session, ItemStack moving, int slot) {
        net.vibmc.inventory.Inventory slots = session.container();
        if (slot == Furnace.INPUT) {
            if (Smelting.burnTime(moving) > 0) return addToSlot(slots, Furnace.FUEL, moving);
            return moving.getAmount();
        }
        if (slot == Furnace.FUEL) {
            if (!Smelting.result(moving).isEmpty()) return addToSlot(slots, Furnace.INPUT, moving);
            return moving.getAmount();
        }
        if (slot >= session.type().topSize()) {
            if (!Smelting.result(moving).isEmpty()) return addToSlot(slots, Furnace.INPUT, moving);
            if (Smelting.burnTime(moving) > 0) return addToSlot(slots, Furnace.FUEL, moving);
            return moving.getAmount();
        }
        return slots.addItem(moving);
    }

    /** Merges as much of {@code stack} as possible into one target slot, returning the remainder. */
    private static int addToSlot(net.vibmc.inventory.Inventory slots, int index, ItemStack stack) {
        ItemStack existing = slots.getSlot(index);
        if (existing.isEmpty()) {
            slots.setSlot(index, stack.copy());
            return 0;
        }
        if (!sameKind(existing, stack)) return stack.getAmount();
        int room = existing.getType().getMaxAmount() - existing.getAmount();
        if (room <= 0) return stack.getAmount();
        int moved = Math.min(room, stack.getAmount());
        ItemStack merged = existing.copy();
        merged.setAmount(existing.getAmount() + moved);
        slots.setSlot(index, merged);
        return stack.getAmount() - moved;
    }

    /** Number keys swap with the hotbar; F swaps with the offhand. */
    private static void swap(ServerPlayer player, WindowSession session, int slot, int button) {
        if (isResultSlot(session, slot)) return;
        if (button != OFFHAND_SWAP && (button < 0 || button > 8)) return;
        ItemStack clicked = get(player, session, slot);
        if (button == OFFHAND_SWAP) {
            ItemStack offhand = player.getOffhandItem();
            if (!clicked.isEmpty() && !accepts(player, session, slot, offhand) && !offhand.isEmpty()) return;
            set(player, session, slot, offhand);
            player.setOffhandItem(clicked);
            return;
        }
        ItemStack hotbar = player.getInventory().getSlot(button);
        if (!clicked.isEmpty() && !accepts(player, session, slot, hotbar) && !hotbar.isEmpty()) return;
        set(player, session, slot, hotbar);
        player.getInventory().setSlot(button, clicked);
    }

    /** Double-clicking collects every matching stack in the window onto the cursor. */
    private static void pickupAll(ServerPlayer player, WindowSession session, int slot) {
        ItemStack clicked = get(player, session, slot);
        ItemStack target = clicked.isEmpty() ? player.getCarriedItem() : clicked;
        if (target.isEmpty()) return;
        ItemStack carried = player.getCarriedItem();
        if (!carried.isEmpty() && !sameKind(carried, target)) return;
        int max = target.getType().getMaxAmount();
        int amount = carried.isEmpty() ? 0 : carried.getAmount();
        if (amount >= max) return;
        int size = session == null ? 46 : session.size();
        for (int index = 0; index < size && amount < max; index++) {
            if (isResultSlot(session, index) || (session == null && index >= 5 && index <= 8)) continue;
            ItemStack stack = get(player, session, index);
            if (stack.isEmpty() || !sameKind(stack, target)) continue;
            int take = Math.min(max - amount, stack.getAmount());
            stack.setAmount(stack.getAmount() - take);
            set(player, session, index, stack.getAmount() <= 0 ? ItemStack.EMPTY : stack);
            amount += take;
        }
        ItemStack collected = target.copy();
        collected.setAmount(amount);
        player.setCarriedItem(collected);
    }

    /**
     * Drag painting. The client sends start, one packet per slot, and end packets separately;
     * the server keeps the selected slots until the drag finishes.
     */
    private static void quickCraft(ServerPlayer player, WindowSession session, int slot, int button) {
        if (button == 0 || button == 4 || button == 8) {
            int type = button == 0 ? DRAG_LEFT : button == 4 ? DRAG_RIGHT : DRAG_MIDDLE;
            DRAGS.put(player, new DragState(type));
            return;
        }
        DragState drag = DRAGS.get(player);
        if (drag == null) return;
        if (button == 1 || button == 5 || button == 9) {
            if (slot >= 0 && canDragInto(player, session, slot, drag)) drag.slots.add(slot);
            return;
        }
        if (button == 2 || button == 6 || button == 10) {
            finishDrag(player, session, drag);
            DRAGS.remove(player);
        }
    }

    private static boolean canDragInto(ServerPlayer player, WindowSession session, int slot, DragState drag) {
        if (isResultSlot(session, slot)) return false;
        if (session == null && slot >= 5 && slot <= 8) return false;
        ItemStack existing = get(player, session, slot);
        if (existing.isEmpty()) return true;
        ItemStack carried = player.getCarriedItem();
        if (drag.type == DRAG_LEFT || carried.isEmpty() || !sameKind(existing, carried)) return false;
        return existing.getAmount() < existing.getType().getMaxAmount();
    }

    private static void finishDrag(ServerPlayer player, WindowSession session, DragState drag) {
        ItemStack carried = player.getCarriedItem();
        if (carried.isEmpty() || drag.slots.isEmpty()) return;
        boolean creative = player.getGameModeEnum() == GameMode.CREATIVE;
        if (drag.type == DRAG_MIDDLE && !creative) return;
        int slots = drag.slots.size();
        int remaining = carried.getAmount();
        int index = 0;
        for (int slot : drag.slots) {
            int amount;
            if (drag.type == DRAG_MIDDLE) {
                amount = carried.getType().getMaxAmount();
            } else if (drag.type == DRAG_LEFT) {
                amount = remaining / (slots - index) + (index < remaining % slots ? 1 : 0);
            } else {
                amount = Math.min(1, remaining);
            }
            if (amount > 0) {
                amount = placeIntoSlot(player, session, slot, carried, amount);
            }
            if (drag.type != DRAG_MIDDLE) remaining -= amount;
            index++;
        }
        if (drag.type == DRAG_MIDDLE) return;
        ItemStack left = carried.copy();
        left.setAmount(Math.max(0, remaining));
        player.setCarriedItem(left);
    }

    /** Paints one share of a dragged stack into a slot, returning how much actually fitted. */
    private static int placeIntoSlot(ServerPlayer player, WindowSession session, int slot,
                                     ItemStack source, int amount) {
        ItemStack existing = get(player, session, slot);
        int room = source.getType().getMaxAmount() - (existing.isEmpty() ? 0 : existing.getAmount());
        int placed = Math.max(0, Math.min(amount, room));
        if (placed <= 0) return 0;
        ItemStack result = source.copy();
        result.setAmount(placed + (existing.isEmpty() ? 0 : existing.getAmount()));
        set(player, session, slot, result);
        return placed;
    }

    /** Q and clicks outside the window drop items into the world as real item entities. */
    private static void dropCarried(ServerPlayer player, int amount) {
        ItemStack carried = player.getCarriedItem();
        if (carried.isEmpty()) return;
        int take = Math.min(amount, carried.getAmount());
        if (take <= 0) return;
        ItemStack dropped = carried.copy();
        dropped.setAmount(take);
        spawnDrop(player, dropped);
        ItemStack left = carried.copy();
        left.setAmount(carried.getAmount() - take);
        player.setCarriedItem(left.getAmount() <= 0 ? ItemStack.EMPTY : left);
    }

    private static void dropSlot(ServerPlayer player, WindowSession session, int slot, int amount) {
        if (isResultSlot(session, slot)) return;
        ItemStack stack = get(player, session, slot);
        if (stack.isEmpty()) return;
        int take = Math.min(amount, stack.getAmount());
        if (take <= 0) return;
        ItemStack dropped = stack.copy();
        dropped.setAmount(take);
        spawnDrop(player, dropped);
        ItemStack left = stack.copy();
        left.setAmount(stack.getAmount() - take);
        set(player, session, slot, left.getAmount() <= 0 ? ItemStack.EMPTY : left);
    }

    private static void spawnDrop(ServerPlayer player, ItemStack stack) {
        World world = player.getWorld();
        if (world == null || stack.isEmpty()) return;
        ItemEntity item = new ItemEntity(world, stack, player.getX(), player.getY() + 0.5, player.getZ(),
                player.getUuid());
        world.addEntity(item);
        ItemEntity.spawnToViewers(item);
    }

    /** Armour slots only take the matching piece; output slots take nothing. */
    private static boolean accepts(ServerPlayer player, WindowSession session, int slot, ItemStack item) {
        if (isResultSlot(session, slot)) return false;
        if (session != null || item == null || item.isEmpty()) return true;
        if (slot >= 5 && slot <= 8) return Armor.slotFor(item) == slot - 5;
        return true;
    }

    private static boolean isResultSlot(WindowSession session, int slot) {
        return session == null ? slot == 0 : session.isResultSlot(slot);
    }

    private static boolean isCraftingResult(WindowSession session, int slot) {
        if (session == null) return slot == 0;
        return session.type() == WindowSession.Type.CRAFTING_TABLE && slot == 0;
    }

    private static CraftingGrid craftingGrid(ServerPlayer player, WindowSession session) {
        return session == null || session.grid() == null ? player.getCrafting() : session.grid();
    }

    private static boolean sameKind(ItemStack first, ItemStack second) {
        return first.getType() == second.getType() && first.getDamageValue() == second.getDamageValue();
    }

    /** How many more of {@code item} an inventory can hold, used before consuming ingredients. */
    private static int roomFor(Inventory inventory, ItemStack item) {
        int room = 0;
        for (ItemStack existing : inventory.getSlots()) {
            if (existing.isEmpty()) {
                room += item.getType().getMaxAmount();
            } else if (sameKind(existing, item)) {
                room += Math.max(0, existing.getType().getMaxAmount() - existing.getAmount());
            }
        }
        return room;
    }

    private static ItemStack get(ServerPlayer player, WindowSession session, int slot) {
        if (session == null) return player.windowSlot(slot);
        int top = session.type().topSize();
        if (slot < top) return session.getTop(slot);
        return player.getInventory().getSlot(playerIndex(slot - top));
    }

    private static void set(ServerPlayer player, WindowSession session, int slot, ItemStack item) {
        if (session == null) { player.setWindowSlot(slot, item); return; }
        int top = session.type().topSize();
        if (slot < top) session.setTop(slot, item);
        else player.getInventory().setSlot(playerIndex(slot - top), item);
    }

    /** Container windows list the main inventory first and the hotbar last. */
    private static int playerIndex(int offset) {
        return offset < 27 ? 9 + offset : offset - 27;
    }

    /** Pushes the authoritative window contents and cursor back to the client. */
    public static void refresh(ServerPlayer player) {
        if (player.getUser() == null) return;
        WindowSession session = player.getOpenWindow();
        int stateId = player.inventoryStateId();
        ItemStack carried = player.sanitizeForClient(player.getCarriedItem());
        if (session == null) {
            player.sendInventory();
        } else {
            List<ItemStack> items = new ArrayList<ItemStack>();
            for (int slot = 0; slot < session.size(); slot++) {
                items.add(player.sanitizeForClient(get(player, session, slot)));
            }
            player.getUser().sendPacket(new WrapperPlayServerWindowItems(
                    session.windowId(), stateId, items, carried));
        }
        // Since 1.17.1 Window Items already carries the cursor stack; older clients need the
        // dedicated slot packet because their Window Items packet has no cursor field.
        if (player.getUser().getClientVersion().isOlderThan(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_17_1)) {
            player.getUser().sendPacket(new WrapperPlayServerSetSlot(
                    CARRIED_SLOT, stateId, CARRIED_SLOT, carried));
        }
    }
}
