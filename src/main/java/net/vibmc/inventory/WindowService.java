package net.vibmc.inventory;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientClickWindow.WindowClickType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerCloseWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerOpenWindow;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetSlot;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerWindowItems;
import net.kyori.adventure.text.Component;
import net.vibmc.crafting.CraftingGrid;
import net.vibmc.crafting.Smelting;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.player.GameMode;
import net.vibmc.world.Effects;
import net.vibmc.world.Furnace;
import net.vibmc.world.World;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Authoritative container windows and all vanilla mouse actions.
 *
 * <p>The server never trusts the client's predicted inventory. Every accepted click resyncs the
 * whole window with a fresh state id, so shift-click, drag painting, dropping, offhand swaps and
 * double-click collection all operate on one code path. Packets are encoded from the receiving
 * client's version; no global "server version" affects menu layout or slot counts.</p>
 */
public final class WindowService {
    private static final int PLAYER_WINDOW = 0;
    private static final int CARRIED_SLOT = -1;
    private static final int OUTSIDE_SLOT = -999;
    private static final int OFFHAND_SWAP = 40;

    private static final int DRAG_LEFT = 0, DRAG_RIGHT = 1, DRAG_MIDDLE = 2;
    private static final Map<ServerPlayer, DragState> DRAGS = new WeakHashMap<ServerPlayer, DragState>();

    private WindowService() {}

    private static final class DragState {
        private final int type;
        private final Set<Integer> slots = new LinkedHashSet<Integer>();

        private DragState(int type) {
            this.type = type;
        }
    }

    /** Builds Open Window with both the legacy and modern fields populated. */
    static WrapperPlayServerOpenWindow openPacket(int windowId, WindowSession.Type type,
                                                  ClientVersion version, Component title) {
        WrapperPlayServerOpenWindow packet = new WrapperPlayServerOpenWindow(
                windowId, type.modernType(version), title);
        packet.setLegacyType(type.legacyId());
        packet.setLegacySlots(type.legacySlots());
        packet.setHorseId(0);
        packet.setUseProvidedWindowTitle(false);
        return packet;
    }

    public static void open(ServerPlayer player, WindowSession session) {
        if (player.getUser() == null || !player.isAlive()
                || player.getGameModeEnum() == GameMode.SPECTATOR) return;
        WindowSession previous = player.getOpenWindow();
        if (previous != null) {
            returnOpenWindowItems(player, previous);
        }
        player.setOpenWindow(session);
        player.nextInventoryStateId();
        player.getUser().sendPacket(openPacket(session.windowId(), session.type(),
                player.getUser().getClientVersion(), Component.text(session.type().title())));
        refresh(player);
        if (session.type() == WindowSession.Type.FURNACE) {
            net.vibmc.world.Furnace furnace = player.getWorld().blockEntities()
                    .allFurnaces().get(session.blockPosition());
            if (furnace != null) furnace.sendProgress(player, session.windowId());
        }
    }

    private static void returnOpenWindowItems(ServerPlayer player, WindowSession session) {
        returnToInventory(player, player.getCarriedItem());
        player.setCarriedItem(ItemStack.EMPTY);
        DRAGS.remove(player);
        if (session != null && session.type() == WindowSession.Type.CHEST) {
            Effects.sound(player.getWorld(), player.getX(), player.getY(), player.getZ(),
                    Sounds.BLOCK_CHEST_CLOSE, SoundCategory.BLOCK, 0.5f, 1.0f);
        }
        if (session != null && session.type() == WindowSession.Type.CRAFTING_TABLE && session.grid() != null) {
            for (ItemStack leftover : session.grid().clearAndCollect()) returnToInventory(player, leftover);
        }
        // Always return the personal 2x2 grid; it's inaccessible while other windows are open.
        for (ItemStack leftover : player.getCrafting().clearAndCollect()) returnToInventory(player, leftover);
    }

    /** Closes the current window, returning cursor and personal-grid contents to the inventory. */
    public static void close(ServerPlayer player, boolean tellClient) {
        WindowSession session = player.getOpenWindow();
        returnOpenWindowItems(player, session);
        if (session != null) {
            // 3x3 contents were already returned in returnOpenWindowItems; keep the block grid state.
            player.setOpenWindow(null);
        }
        player.nextInventoryStateId();
        if (tellClient && player.getUser() != null) {
            player.getUser().sendPacket(new WrapperPlayServerCloseWindow(
                    session == null ? PLAYER_WINDOW : session.windowId()));
        }
        refresh(player);
    }

    private static void returnToInventory(ServerPlayer player, ItemStack item) {
        if (item == null || item.isEmpty()) return;
        int leftover = player.getInventory().addItem(item);
        if (leftover > 0) spawnDrop(player, withAmount(item, leftover));
    }

    public static void click(ServerPlayer player, int windowId, int slot, int button, WindowClickType type) {
        click(player, windowId, slot, button, type, -1, -1);
    }

    public static void click(ServerPlayer player, int windowId, int slot, int button,
                             WindowClickType type, int actionNumber) {
        click(player, windowId, slot, button, type, actionNumber, -1);
    }

    /**
     * Applies a click and resynchronises. 1.17.1+ clients echo the state id; an out-of-date id
     * means their inventory has already drifted, so the click is discarded and a fresh window is
     * sent. Older clients wait for a transaction confirmation instead.
     */
    public static void click(ServerPlayer player, int windowId, int slot, int button,
                             WindowClickType type, int actionNumber, int clientStateId) {
        WindowSession session = player.getOpenWindow();
        boolean stale = usesStateId(player) && clientStateId >= 0
                && clientStateId != player.inventoryStateId();
        try {
            player.nextInventoryStateId();
            if (!stale) apply(player, windowId, slot, button, type);
        } finally {
            confirm(player, windowId, actionNumber);
            refresh(player);
            if (!stale && session != null && windowId == session.windowId()) {
                refreshSharedViewers(player, session);
            }
        }
    }

    private static boolean usesStateId(ServerPlayer player) {
        return player.getUser() == null || player.getUser().getClientVersion().isNewerThanOrEquals(
                ClientVersion.V_1_17_1);
    }

    private static void confirm(ServerPlayer player, int windowId, int actionNumber) {
        if (player.getUser() == null || actionNumber < 0) return;
        if (player.getUser().getClientVersion().isNewerThanOrEquals(ClientVersion.V_1_17)) return;
        player.getUser().sendPacket(new com.github.retrooper.packetevents.wrapper.play.server
                .WrapperPlayServerWindowConfirmation(windowId, (short) actionNumber, true));
    }

    private static void apply(ServerPlayer player, int windowId, int slot, int button, WindowClickType type) {
        if (player.getGameModeEnum() == GameMode.SPECTATOR || !player.isAlive()) return;
        WindowSession session = player.getOpenWindow();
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
        if (slot < 0 || slot >= size(player, session)) return;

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

    private static int size(ServerPlayer player, WindowSession session) {
        if (session != null) return session.size();
        ClientVersion version = player.getUser() == null ? null : player.getUser().getClientVersion();
        return PlayerInventory.windowSlots(version);
    }

    /** Left click swaps or merges the whole stack; right click splits or places one. */
    private static void pickup(ServerPlayer player, WindowSession session, int slot, int button) {
        ItemStack carried = player.getCarriedItem();
        ItemStack clicked = get(player, session, slot);
        if (isResultSlot(session, slot)) {
            takeResult(player, session, slot, carried, clicked);
            return;
        }
        if (button == 1) {
            rightClick(player, session, slot, carried, clicked);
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
            set(player, session, slot, withAmount(clicked, clicked.getAmount() + moved));
            player.setCarriedItem(withAmount(carried, carried.getAmount() - moved));
            return;
        }
        if (!accepts(player, session, slot, carried)) return;
        set(player, session, slot, carried);
        player.setCarriedItem(clicked);
    }

    private static void takeResult(ServerPlayer player, WindowSession session, int slot,
                                   ItemStack carried, ItemStack clicked) {
        if (clicked.isEmpty()) return;
        if (!carried.isEmpty() && (!sameKind(carried, clicked)
                || carried.getAmount() + clicked.getAmount() > carried.getType().getMaxAmount())) return;
        ItemStack taken = clicked.copy();
        if (!carried.isEmpty()) taken.setAmount(carried.getAmount() + clicked.getAmount());
        player.setCarriedItem(taken);
        if (isCraftingResult(session, slot)) craftingGrid(player, session).consumeIngredients();
        else set(player, session, slot, ItemStack.EMPTY);
        Effects.soundTo(player, Sounds.ENTITY_ITEM_PICKUP, SoundCategory.PLAYER, 0.3f, 1.6f);
    }

    private static void rightClick(ServerPlayer player, WindowSession session, int slot,
                                   ItemStack carried, ItemStack clicked) {
        if (carried.isEmpty()) {
            if (clicked.isEmpty()) return;
            int half = (clicked.getAmount() + 1) / 2;
            player.setCarriedItem(withAmount(clicked, half));
            set(player, session, slot, withAmount(clicked, clicked.getAmount() - half));
            return;
        }
        if (!clicked.isEmpty() && !sameKind(clicked, carried)) return;
        int existing = clicked.isEmpty() ? 0 : clicked.getAmount();
        if (existing + 1 > carried.getType().getMaxAmount()) return;
        ItemStack placed = withAmount(carried, existing + 1);
        if (!accepts(player, session, slot, placed)) return;
        set(player, session, slot, placed);
        player.setCarriedItem(withAmount(carried, carried.getAmount() - 1));
    }

    /** Shift-click moves a stack between the menu half and the player half. */
    private static void quickMove(ServerPlayer player, WindowSession session, int slot) {
        ItemStack moving = get(player, session, slot);
        if (moving.isEmpty()) return;
        if (isResultSlot(session, slot)) {
            if (isCraftingResult(session, slot)) {
                for (int crafted = 0; crafted < 256; crafted++) {
                    ItemStack result = get(player, session, slot);
                    if (result.isEmpty()) return;
                    // addItem stores whatever fits, so a partial fit used to hand out free items
                    // without consuming the ingredients.
                    if (roomFor(player.getInventory(), result) < result.getAmount()) return;
                    int leftover = player.getInventory().addItem(result);
                    if (leftover == result.getAmount()) return;
                    if (leftover > 0) {
                        set(player, session, slot, withAmount(result, leftover));
                        return;
                    }
                    craftingGrid(player, session).consumeIngredients();
                }
                return;
            }
            int leftover = player.getInventory().addItem(moving);
            if (leftover == moving.getAmount()) return;
            if (leftover <= 0) {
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
        set(player, session, slot, leftover <= 0 ? ItemStack.EMPTY : withAmount(moving, leftover));
    }

    private static void moveResult(ServerPlayer player, WindowSession session, int slot, ItemStack moving) {
        if (isCraftingResult(session, slot)
                && player.getInventory().roomFor(moving) < moving.getAmount()) return;
        int leftover = player.getInventory().addItem(moving);
        if (leftover == moving.getAmount()) return;
        if (isCraftingResult(session, slot)) craftingGrid(player, session).consumeIngredients();
        else set(player, session, slot, leftover <= 0 ? ItemStack.EMPTY : withAmount(moving, leftover));
    }

    private static int insertIntoTop(ServerPlayer player, WindowSession session, ItemStack moving, int slot) {
        if (session == null) {
            int armorSlot = Armor.slotFor(moving);
            if (armorSlot >= 0 && player.getArmorPiece(armorSlot).isEmpty()) {
                player.setArmorPiece(armorSlot, moving);
                return 0;
            }
            if (slot >= 36 && slot <= 44) return addToMainRange(player.getInventory(), 9, 35, moving);
            if (slot >= 9 && slot <= 35) return addToMainRange(player.getInventory(), 0, 8, moving);
            return moving.getAmount();
        }
        if (session.type() == WindowSession.Type.CRAFTING_TABLE) return insertIntoCraftingGrid(session, moving);
        if (session.type() == WindowSession.Type.FURNACE) return insertIntoFurnace(session, moving, slot);
        return session.container().addItem(moving);
    }

    private static int insertIntoCraftingGrid(WindowSession session, ItemStack moving) {
        CraftingGrid grid = session.grid();
        if (grid == null) return moving.getAmount();
        for (int slot = 0; slot < grid.size(); slot++) {
            ItemStack existing = grid.getSlot(slot);
            if (existing.isEmpty()) {
                grid.setSlot(slot, moving.copy());
                return 0;
            }
            if (!sameKind(existing, moving)) continue;
            int room = existing.getType().getMaxAmount() - existing.getAmount();
            if (room <= 0) continue;
            int moved = Math.min(room, moving.getAmount());
            grid.setSlot(slot, withAmount(existing, existing.getAmount() + moved));
            return moving.getAmount() - moved;
        }
        return moving.getAmount();
    }

    private static int insertIntoFurnace(WindowSession session, ItemStack moving, int slot) {
        Inventory slots = session.container();
        if (slot == Furnace.INPUT) {
            return Smelting.burnTime(moving) > 0 ? addToSlot(slots, Furnace.FUEL, moving) : moving.getAmount();
        }
        if (slot == Furnace.FUEL) {
            return !Smelting.result(moving).isEmpty() ? addToSlot(slots, Furnace.INPUT, moving) : moving.getAmount();
        }
        if (slot >= session.type().topSize()) {
            if (!Smelting.result(moving).isEmpty()) {
                int leftover = addToSlot(slots, Furnace.INPUT, moving);
                if (leftover <= 0) return 0;
                if (Smelting.burnTime(moving) > 0) {
                    return addToSlot(slots, Furnace.FUEL, withAmount(moving, leftover));
                }
                return leftover;
            }
            if (Smelting.burnTime(moving) > 0) return addToSlot(slots, Furnace.FUEL, moving);
            return moving.getAmount();
        }
        return slots.addItem(moving);
    }

    private static int addToSlot(Inventory slots, int index, ItemStack stack) {
        ItemStack existing = slots.getSlot(index);
        if (existing.isEmpty()) {
            int amount = Math.min(stack.getAmount(), stack.getType().getMaxAmount());
            slots.setSlot(index, withAmount(stack, amount));
            return stack.getAmount() - amount;
        }
        if (!sameKind(existing, stack)) return stack.getAmount();
        int room = existing.getType().getMaxAmount() - existing.getAmount();
        if (room <= 0) return stack.getAmount();
        int moved = Math.min(room, stack.getAmount());
        slots.setSlot(index, withAmount(existing, existing.getAmount() + moved));
        return stack.getAmount() - moved;
    }

    private static int addToMainRange(Inventory inventory, int start, int end, ItemStack stack) {
        int remaining = stack.getAmount();
        for (int slot = start; slot <= end && remaining > 0; slot++) {
            ItemStack existing = inventory.getSlot(slot);
            if (existing.isEmpty() || !sameKind(existing, stack)) continue;
            int room = existing.getType().getMaxAmount() - existing.getAmount();
            if (room <= 0) continue;
            int moved = Math.min(room, remaining);
            inventory.setSlot(slot, withAmount(existing, existing.getAmount() + moved));
            remaining -= moved;
        }
        int max = stack.getType().getMaxAmount();
        for (int slot = start; slot <= end && remaining > 0; slot++) {
            if (!inventory.getSlot(slot).isEmpty()) continue;
            int moved = Math.min(max, remaining);
            inventory.setSlot(slot, withAmount(stack, moved));
            remaining -= moved;
        }
        return remaining;
    }

    /** Number keys swap with the hotbar; F swaps with the offhand. */
    private static void swap(ServerPlayer player, WindowSession session, int slot, int button) {
        if (isResultSlot(session, slot)) return;
        if (button != OFFHAND_SWAP && (button < 0 || button > 8)) return;
        ItemStack clicked = get(player, session, slot);
        if (button == OFFHAND_SWAP) {
            ItemStack offhand = player.getOffhandItem();
            if (!offhand.isEmpty() && !clicked.isEmpty() && !accepts(player, session, slot, offhand)) return;
            set(player, session, slot, offhand);
            player.setOffhandItem(clicked);
            return;
        }
        ItemStack hotbar = player.getInventory().getSlot(button);
        if (!hotbar.isEmpty() && !accepts(player, session, slot, hotbar)) return;
        set(player, session, slot, hotbar);
        player.getInventory().setSlot(button, clicked);
    }

    /** Double click collects every matching stack in the window onto the cursor. */
    private static void pickupAll(ServerPlayer player, WindowSession session, int slot) {
        ItemStack clicked = get(player, session, slot);
        ItemStack target = clicked.isEmpty() ? player.getCarriedItem() : clicked;
        if (target.isEmpty()) return;
        ItemStack carried = player.getCarriedItem();
        if (!carried.isEmpty() && !sameKind(carried, target)) return;
        int max = target.getType().getMaxAmount();
        int amount = carried.isEmpty() ? 0 : carried.getAmount();
        if (amount >= max) return;
        int size = size(player, session);
        // Vanilla collects partial stacks before full stacks.
        for (int pass = 0; pass < 2 && amount < max; pass++) {
            boolean partialOnly = pass == 0;
            for (int index = 0; index < size && amount < max; index++) {
                if (isResultSlot(session, index) || (session == null && index >= 5 && index <= 8)) continue;
                ItemStack found = get(player, session, index);
                if (found.isEmpty() || !sameKind(found, target)) continue;
                if (partialOnly && found.getAmount() >= max) continue;
                int take = Math.min(max - amount, found.getAmount());
                set(player, session, index, withAmount(found, found.getAmount() - take));
                amount += take;
            }
        }
        player.setCarriedItem(withAmount(target, amount));
    }

    /** Drag painting: start, one packet per slot, then end. */
    private static void quickCraft(ServerPlayer player, WindowSession session, int slot, int button) {
        if (button == 0 || button == 4 || button == 8) {
            DRAGS.put(player, new DragState(button == 0 ? DRAG_LEFT : button == 4 ? DRAG_RIGHT : DRAG_MIDDLE));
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
        if (isResultSlot(session, slot) || (session == null && slot >= 5 && slot <= 8)) return false;
        ItemStack existing = get(player, session, slot);
        if (existing.isEmpty()) return true;
        ItemStack carried = player.getCarriedItem();
        if (carried.isEmpty() || !sameKind(existing, carried)) return false;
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
            if (drag.type == DRAG_MIDDLE) amount = carried.getType().getMaxAmount();
            else if (drag.type == DRAG_LEFT) {
                amount = remaining / (slots - index) + (index < remaining % slots ? 1 : 0);
            } else amount = Math.min(1, remaining);
            if (amount > 0) amount = placeIntoSlot(player, session, slot, carried, amount);
            if (drag.type != DRAG_MIDDLE) remaining -= amount;
            index++;
        }
        if (drag.type != DRAG_MIDDLE) {
            player.setCarriedItem(withAmount(carried, Math.max(0, remaining)));
        }
    }

    private static int placeIntoSlot(ServerPlayer player, WindowSession session, int slot,
                                     ItemStack source, int amount) {
        ItemStack existing = get(player, session, slot);
        int room = source.getType().getMaxAmount() - (existing.isEmpty() ? 0 : existing.getAmount());
        int placed = Math.max(0, Math.min(amount, room));
        if (placed <= 0) return 0;
        set(player, session, slot, withAmount(source, placed + (existing.isEmpty() ? 0 : existing.getAmount())));
        return placed;
    }

    /** Q and clicks outside the window drop items into the world. */
    private static void dropCarried(ServerPlayer player, int amount) {
        ItemStack carried = player.getCarriedItem();
        if (carried.isEmpty()) return;
        int take = Math.min(amount, carried.getAmount());
        if (take <= 0) return;
        spawnDrop(player, withAmount(carried, take));
        player.setCarriedItem(withAmount(carried, carried.getAmount() - take));
    }

    private static void dropSlot(ServerPlayer player, WindowSession session, int slot, int amount) {
        if (isResultSlot(session, slot)) return;
        ItemStack stack = get(player, session, slot);
        if (stack.isEmpty()) return;
        int take = Math.min(amount, stack.getAmount());
        if (take <= 0) return;
        spawnDrop(player, withAmount(stack, take));
        set(player, session, slot, withAmount(stack, stack.getAmount() - take));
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
        return slot < 5 || slot > 8 || Armor.slotFor(item) == slot - 5;
    }

    private static boolean isResultSlot(WindowSession session, int slot) {
        return session == null ? slot == 0 : session.isResultSlot(slot);
    }

    private static boolean isCraftingResult(WindowSession session, int slot) {
        return session == null ? slot == 0 : session.type() == WindowSession.Type.CRAFTING_TABLE && slot == 0;
    }

    private static CraftingGrid craftingGrid(ServerPlayer player, WindowSession session) {
        return session == null || session.grid() == null ? player.getCrafting() : session.grid();
    }

    private static int roomFor(Inventory inventory, ItemStack item) {
        return inventory == null || item == null ? 0 : inventory.roomFor(item);
    }

    private static boolean sameKind(ItemStack first, ItemStack second) {
        return Inventory.similar(first, second);
    }

    private static ItemStack withAmount(ItemStack source, int amount) {
        if (amount <= 0) return ItemStack.EMPTY;
        ItemStack copy = source.copy();
        copy.setAmount(amount);
        return copy;
    }

    /** Pushes authoritative contents and cursor back to the client. */
    public static void refresh(ServerPlayer player) {
        if (player.getUser() == null) return;
        ClientVersion version = player.getUser().getClientVersion();
        WindowSession session = player.getOpenWindow();
        int stateId = player.inventoryStateId();
        ItemStack carried = player.sanitizeForClient(player.getCarriedItem());

        List<ItemStack> items = new ArrayList<ItemStack>();
        if (session == null) {
            int count = PlayerInventory.windowSlots(version);
            for (int slot = 0; slot < count; slot++) items.add(player.sanitizeForClient(player.windowSlot(slot)));
        } else {
            for (int slot = 0; slot < session.size(); slot++) {
                items.add(player.sanitizeForClient(get(player, session, slot)));
            }
        }
        player.getUser().sendPacket(new WrapperPlayServerWindowItems(
                session == null ? PLAYER_WINDOW : session.windowId(), stateId, items, carried));

        // Window Items only carries the cursor since 1.17.1; older clients need Set Slot.
        if (version.isOlderThan(ClientVersion.V_1_17_1)) {
            player.getUser().sendPacket(new WrapperPlayServerSetSlot(CARRIED_SLOT, stateId, CARRIED_SLOT, carried));
        }
    }

    /**
     * Refreshes other online players looking at the same block container. Each viewer keeps its own
     * window id, state id, cursor, and player inventory, while shared top slots come from the block.
     */
    public static void refreshSharedViewers(ServerPlayer actor, WindowSession session) {
        if (session == null || !session.isBlockBacked()) return;
        net.vibmc.server.VibMC server = net.vibmc.server.VibMC.getInstance();
        if (server != null) {
            refreshSharedViewers(actor, session, server.getPlayerManager().getOnlinePlayers());
            return;
        }
        if (actor == null || actor.getWorld() == null) return;
        List<ServerPlayer> viewers = new ArrayList<ServerPlayer>();
        for (net.vibmc.entity.Entity entity : actor.getWorld().getEntities()) {
            if (entity instanceof ServerPlayer) viewers.add((ServerPlayer) entity);
        }
        refreshSharedViewers(actor, session, viewers);
    }

    static void refreshSharedViewers(ServerPlayer actor, WindowSession session,
                                     Iterable<ServerPlayer> viewers) {
        if (session == null || !session.isBlockBacked() || viewers == null) return;
        for (ServerPlayer viewer : viewers) {
            if (viewer == null || viewer == actor || viewer.getUser() == null || !viewer.isInWorld()) continue;
            if (actor != null && viewer.getWorld() != actor.getWorld()) continue;
            WindowSession open = viewer.getOpenWindow();
            if (open == null || open.type() != session.type()) continue;
            if (open.blockPosition() != session.blockPosition()) continue;
            refreshSharedViewer(viewer, open);
        }
    }

    private static void refreshSharedViewer(ServerPlayer viewer, WindowSession session) {
        int stateId = viewer.nextInventoryStateId();
        if (viewer.getUser() == null) return;
        ClientVersion version = viewer.getUser().getClientVersion();
        ItemStack carried = viewer.sanitizeForClient(viewer.getCarriedItem());

        List<ItemStack> items = new ArrayList<ItemStack>();
        for (int slot = 0; slot < session.size(); slot++) {
            items.add(viewer.sanitizeForClient(get(viewer, session, slot)));
        }
        viewer.getUser().sendPacket(new WrapperPlayServerWindowItems(
                session.windowId(), stateId, items, carried));
        if (version.isOlderThan(ClientVersion.V_1_17_1)) {
            viewer.getUser().sendPacket(new WrapperPlayServerSetSlot(CARRIED_SLOT, stateId, CARRIED_SLOT, carried));
        }
        if (session.type() == WindowSession.Type.FURNACE) {
            net.vibmc.world.Furnace furnace = viewer.getWorld().blockEntities()
                    .allFurnaces().get(session.blockPosition());
            if (furnace != null) furnace.sendProgress(viewer, session.windowId());
        }
    }

    private static ItemStack get(ServerPlayer player, WindowSession session, int slot) {
        if (session == null) return player.windowSlot(slot);
        int top = session.type().topSize();
        return slot < top ? session.getTop(slot) : player.getInventory().getSlot(playerIndex(slot - top));
    }

    private static void set(ServerPlayer player, WindowSession session, int slot, ItemStack item) {
        if (session == null) {
            player.setWindowSlot(slot, item);
            return;
        }
        int top = session.type().topSize();
        if (slot < top) session.setTop(slot, item);
        else player.getInventory().setSlot(playerIndex(slot - top), item);
    }

    /** Container windows list the main inventory first and the hotbar last. */
    private static int playerIndex(int offset) {
        return offset < 27 ? 9 + offset : offset - 27;
    }
}
