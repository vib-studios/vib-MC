package net.vibmc.network.packetevents;
import net.vibmc.world.Blocks;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.*;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.player.GameMode;
import net.vibmc.server.VibMC;
import net.vibmc.world.BlockInteractionService;

/** Decodes packets on Netty and applies all gameplay state changes on the server tick thread. */
public final class VibGameplayPacketListener implements PacketListener {
    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer)) return;
        ServerPlayer player = (ServerPlayer) event.getPlayer();

        if (WrapperPlayClientPlayerFlying.isFlying(event.getPacketType())) {
            WrapperPlayClientPlayerFlying wrapper = new WrapperPlayClientPlayerFlying(event);
            Location location = wrapper.getLocation();
            boolean positionChanged = wrapper.hasPositionChanged();
            boolean rotationChanged = wrapper.hasRotationChanged();
            boolean onGround = wrapper.isOnGround();
            double x = location.getX(), y = location.getY(), z = location.getZ();
            float yaw = location.getYaw(), pitch = location.getPitch();
            submit(player, () -> {
                if(player.isAwaitingTeleportConfirmation())return;
                if (positionChanged && rotationChanged) player.setPositionAndRotation(x, y, z, yaw, pitch);
                else if (positionChanged) player.setPosition(x, y, z);
                else if (rotationChanged) player.setRotation(yaw, pitch);
                player.setOnGround(onGround);
                player.handleClientMovement(onGround);
                VibMC.getInstance().getPlayerManager().broadcastPlayerPosition(player);
            });
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY
                || event.getPacketType() == PacketType.Play.Client.ATTACK) {
            // Since 26.1 attacking is its own packet; older clients still use Interact Entity.
            int entityId = attackEntityId(event);
            if (entityId >= 0) {
                submit(player, () -> {
                    if (player.getGameModeEnum() == GameMode.SPECTATOR)
                        VibMC.getInstance().getPlayerManager().handleSpectatorInteraction(player, entityId);
                    else VibMC.getInstance().getPlayerManager().handleAttack(player, entityId);
                });
            }
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.SPECTATE) {
            java.util.UUID target=new WrapperPlayClientSpectate(event).getTargetUUID();
            submit(player,()->VibMC.getInstance().getPlayerManager().handleSpectateTeleport(player,target));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION) {
            String action=new WrapperPlayClientEntityAction(event).getAction().name();
            if("START_SNEAKING".equals(action))submit(player,()->{player.setSneaking(true);player.resetSpectatorCamera(true);});
            else if("STOP_SNEAKING".equals(action))submit(player,()->player.setSneaking(false));
            else if("START_SPRINTING".equals(action))submit(player,()->player.setSprinting(true));
            else if("STOP_SPRINTING".equals(action))submit(player,()->player.setSprinting(false));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_ABILITIES) {
            boolean flying = new WrapperPlayClientPlayerAbilities(event).isFlying();
            submit(player, () -> player.setFlying(player.isAllowFlight() && flying));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT) {
            WrapperPlayClientPlayerBlockPlacement wrapper = new WrapperPlayClientPlayerBlockPlacement(event);
            Vector3i position = wrapper.getBlockPosition();
            int x = position.getX(), y = position.getY(), z = position.getZ(), face = wrapper.getFaceId();
            int sequence=wrapper.getSequence();
            com.github.retrooper.packetevents.protocol.player.InteractionHand hand = wrapper.getHand();
            submit(player, () -> {
                BlockInteractionService.place(player, x, y, z, face, hand);
                player.acknowledgeBlockChange(sequence);
            });
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CLIENT_STATUS) {
            WrapperPlayClientClientStatus.Action action = new WrapperPlayClientClientStatus(event).getAction();
            if (action == WrapperPlayClientClientStatus.Action.PERFORM_RESPAWN) {
                submit(player, () -> VibMC.getInstance().getPlayerManager().respawnPlayer(player));
            }
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PICK_ITEM) {
            WrapperPlayClientPickItem wrapper = new WrapperPlayClientPickItem(event);
            int slot = wrapper.getSlot();
            submit(player, () -> handlePickItem(player, slot));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PICK_ITEM_FROM_BLOCK) {
            WrapperPlayClientPickItemFromBlock wrapper = new WrapperPlayClientPickItemFromBlock(event);
            Vector3i pos = wrapper.getBlockPos();
            boolean includeData = wrapper.isIncludeData();
            submit(player, () -> handlePickItemFromBlock(player, pos, includeData));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PICK_ITEM_FROM_ENTITY) {
            WrapperPlayClientPickItemFromEntity wrapper = new WrapperPlayClientPickItemFromEntity(event);
            int entityId = wrapper.getEntityId();
            boolean includeData = wrapper.isIncludeData();
            submit(player, () -> handlePickItemFromEntity(player, entityId, includeData));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CHANGE_GAME_MODE) {
            WrapperPlayClientChangeGameMode wrapper = new WrapperPlayClientChangeGameMode(event);
            com.github.retrooper.packetevents.protocol.player.GameMode peMode = wrapper.getGameMode();
            submit(player, () -> handleChangeGameMode(player, peMode));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CREATIVE_INVENTORY_ACTION) {
            WrapperPlayClientCreativeInventoryAction wrapper = new WrapperPlayClientCreativeInventoryAction(event);
            int slot = wrapper.getSlot();
            ItemStack stack = wrapper.getItemStack();
            submit(player, () -> handleCreativeInventoryAction(player, slot, stack));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CHAT_COMMAND) {
            String command = new WrapperPlayClientChatCommand(event).getCommand();
            submit(player, () -> VibMC.getInstance().getPlayerManager().handleChat(player, "/" + command));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CHAT_COMMAND_UNSIGNED) {
            String command = new WrapperPlayClientChatCommandUnsigned(event).getCommand();
            submit(player, () -> VibMC.getInstance().getPlayerManager().handleChat(player, "/" + command));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CHAT_MESSAGE) {
            String message = new WrapperPlayClientChatMessage(event).getMessage();
            submit(player, () -> VibMC.getInstance().getPlayerManager().handleChat(player, message));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.HELD_ITEM_CHANGE) {
            int slot = new WrapperPlayClientHeldItemChange(event).getSlot();
            submit(player, () -> handleHeldItemChange(player, slot));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.ANIMATION) {
            WrapperPlayClientAnimation wrapper = new WrapperPlayClientAnimation(event);
            com.github.retrooper.packetevents.protocol.player.InteractionHand hand = wrapper.getHand();
            submit(player, () -> net.vibmc.world.Effects.swing(player, hand));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CLICK_WINDOW) {
            WrapperPlayClientClickWindow wrapper = new WrapperPlayClientClickWindow(event);
            int windowId = wrapper.getWindowId(), slot = wrapper.getSlot(), button = wrapper.getButton();
            WrapperPlayClientClickWindow.WindowClickType clickType = wrapper.getWindowClickType();
            int action = wrapper.getActionNumber().orElse(-1);
            int stateId = wrapper.getStateId().orElse(-1);
            submit(player, () -> net.vibmc.inventory.WindowService.click(
                    player, windowId, slot, button, clickType, action, stateId));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.CLOSE_WINDOW) {
            submit(player, () -> net.vibmc.inventory.WindowService.close(player, false));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.USE_ITEM) {
            WrapperPlayClientUseItem wrapper = new WrapperPlayClientUseItem(event);
            com.github.retrooper.packetevents.protocol.player.InteractionHand hand = wrapper.getHand();
            int sequence = wrapper.getSequence();
            boolean modernAim = player.getUser() != null && player.getUser().getClientVersion()
                    .isNewerThanOrEquals(com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_21);
            float yaw = modernAim ? wrapper.getYaw() : player.getYaw();
            float pitch = modernAim ? wrapper.getPitch() : player.getPitch();
            submit(player, () -> {
                net.vibmc.world.BlockInteractionService.useItem(player, hand, yaw, pitch);
                player.acknowledgeBlockChange(sequence);
            });
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_DIGGING) {
            WrapperPlayClientPlayerDigging wrapper = new WrapperPlayClientPlayerDigging(event);
            Vector3i position = wrapper.getBlockPosition();
            com.github.retrooper.packetevents.protocol.player.DiggingAction action = wrapper.getAction();
            int x = position.getX(), y = position.getY(), z = position.getZ(), sequence = wrapper.getSequence();
            submit(player, () -> {
                handlePlayerDigging(player, action, x, y, z);
                player.acknowledgeBlockChange(sequence);
            });
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.TELEPORT_CONFIRM) {
            int teleportId=new WrapperPlayClientTeleportConfirm(event).getTeleportId();
            submit(player,()->player.confirmTeleport(teleportId));
            event.setCancelled(true);
        } else if (event.getPacketType() == PacketType.Play.Client.KEEP_ALIVE
                || event.getPacketType() == PacketType.Play.Client.CLIENT_SETTINGS
                || event.getPacketType() == PacketType.Play.Client.PLUGIN_MESSAGE) {
            event.setCancelled(true);
        }
    }

    /**
    /**
     * The main-thread queue is shared by every connection, so without a per-player cap one
     * client flooding packets fills it and every other player gets disconnected as well.
     */
    private static final int MAX_PENDING_PER_PLAYER = 1024;

    /**
     * Extracts the attacked entity id from either packet layout. Returns a negative id for
     * right-click interactions that are not attacks. Kept separate from {@link #onPacketReceive}
     * so both wire formats can be regression tested without starting a server.
     */
    static int attackEntityId(PacketReceiveEvent event) {
        if (event.getPacketType() == PacketType.Play.Client.ATTACK) {
            return new WrapperPlayClientAttack(event).getEntityId();
        }
        if (event.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity wrapper = new WrapperPlayClientInteractEntity(event);
            return wrapper.getAction() == WrapperPlayClientInteractEntity.InteractAction.ATTACK
                    ? wrapper.getEntityId() : -1;
        }
        return -1;
    }

    private static void submit(ServerPlayer player, Runnable action) {
        VibMC server = VibMC.getInstance();
        java.util.concurrent.atomic.AtomicInteger pending = player.pendingActions();
        if (pending.incrementAndGet() > MAX_PENDING_PER_PLAYER) {
            pending.decrementAndGet();
            player.disconnect("Too many packets");
            return;
        }
        boolean accepted = server.executeOnMainThread(() -> {
            pending.decrementAndGet();
            if (!player.isOpen() || !player.isInWorld() || player.getUuid() == null
                    || server.getPlayerManager().getPlayer(player.getUuid()) != player) return;
            action.run();
        });
        if (!accepted) {
            pending.decrementAndGet();
            player.disconnect("Server overloaded: too many pending gameplay actions");
        }
    }

    static void handleCreativeInventoryAction(ServerPlayer player, int slot, ItemStack stack) {
        if (player == null || player.getGameModeEnum() != GameMode.CREATIVE) {
            if (player != null) player.sendInventory();
            return;
        }
        ItemStack item = stack == null ? ItemStack.EMPTY : stack.copy();
        if (slot == -1) {
            if (!item.isEmpty()) dropCreativeItem(player, item);
            player.sendInventory();
            return;
        }
        int windowSlots = net.vibmc.inventory.PlayerInventory.windowSlots(
                player.getUser() == null ? com.github.retrooper.packetevents.protocol.player.ClientVersion.getLatest()
                        : player.getUser().getClientVersion());
        if (slot <= 0 || slot >= windowSlots) {
            player.sendInventory();
            return;
        }
        player.setWindowSlot(slot, item);
        player.sendInventory();
    }

    static void handlePlayerDigging(ServerPlayer player,
                                     com.github.retrooper.packetevents.protocol.player.DiggingAction action,
                                     int x, int y, int z) {
        if (player == null || action == null || !player.isAlive()) return;
        switch (action) {
            case START_DIGGING:
                BlockInteractionService.dig(player, 0, x, y, z);
                return;
            case FINISHED_DIGGING:
                BlockInteractionService.dig(player, 2, x, y, z);
                return;
            case CANCELLED_DIGGING:
                BlockInteractionService.dig(player, 1, x, y, z);
                return;
            case DROP_ITEM:
                dropHeldItem(player, 1);
                return;
            case DROP_ITEM_STACK:
                dropHeldItem(player, Integer.MAX_VALUE);
                return;
            case SWAP_ITEM_WITH_OFFHAND:
                swapOffhand(player);
                return;
            case RELEASE_USE_ITEM:
            case CHANGE_DESTROY_DIRECTION:
            case STAB:
            default:
                return;
        }
    }

    private static void dropHeldItem(ServerPlayer player, int amount) {
        if (player == null || amount <= 0) return;
        if (player.getGameModeEnum() == GameMode.SPECTATOR) return;
        net.vibmc.inventory.Inventory inventory = player.getInventory();
        int slot = player.getHeldItemSlot();
        ItemStack stack = inventory.getSlot(slot);
        if (stack == null || stack.isEmpty()) return;
        int take = Math.min(amount, stack.getAmount());
        ItemStack drop = stack.copy();
        drop.setAmount(take);
        spawnDroppedItem(player, drop);
        if (player.getGameModeEnum() == GameMode.CREATIVE) {
            // Creative inventory is unlimited: dropping spawns a copy, the held stack stays intact.
            player.sendInventory();
            return;
        }
        ItemStack remaining = stack.copy();
        remaining.setAmount(stack.getAmount() - take);
        inventory.setSlot(slot, remaining.getAmount() <= 0 ? ItemStack.EMPTY : remaining);
        player.sendInventory();
        player.broadcastEquipment();
    }

    private static void swapOffhand(ServerPlayer player) {
        if (player == null) return;
        if (player.getGameModeEnum() == GameMode.SPECTATOR) return;
        ItemStack main = player.getInventory().getSlot(player.getHeldItemSlot());
        ItemStack offhand = player.getOffhandItem();
        player.getInventory().setSlot(player.getHeldItemSlot(), offhand == null ? ItemStack.EMPTY : offhand.copy());
        player.setOffhandItem(main == null ? ItemStack.EMPTY : main.copy());
        player.sendInventory();
        player.broadcastEquipment();
    }

    private static void spawnDroppedItem(ServerPlayer player, ItemStack stack) {
        net.vibmc.world.World world = player.getWorld();
        if (world == null || stack == null || stack.isEmpty()) return;
        net.vibmc.entity.mob.ItemEntity item = new net.vibmc.entity.mob.ItemEntity(
                world, stack.copy(), player.getX(), player.getY() + 1.3, player.getZ(), player.getUuid());
        double yawRad = Math.toRadians(player.getYaw());
        double pitchRad = Math.toRadians(player.getPitch());
        double speed = 0.3;
        item.setVelocity(
                -Math.sin(yawRad) * Math.cos(pitchRad) * speed,
                -Math.sin(pitchRad) * speed + 0.1,
                Math.cos(yawRad) * Math.cos(pitchRad) * speed);
        world.addEntity(item);
        net.vibmc.entity.mob.ItemEntity.spawnToViewers(item);
    }

    private static void dropCreativeItem(ServerPlayer player, ItemStack stack) {
        net.vibmc.world.World world = player.getWorld();
        if (world == null || stack == null || stack.isEmpty()) return;
        net.vibmc.entity.mob.ItemEntity item = new net.vibmc.entity.mob.ItemEntity(
                world, stack, player.getX(), player.getY() + 0.5, player.getZ(), player.getUuid());
        world.addEntity(item);
        net.vibmc.entity.mob.ItemEntity.spawnToViewers(item);
    }

    // --- Gamemode switcher (F3+F4) 1.21.6+ ---
    static void handleChangeGameMode(ServerPlayer player, com.github.retrooper.packetevents.protocol.player.GameMode peMode) {
        if (peMode == null) return;
        // Map PacketEvents GameMode to vib-MC GameMode
        GameMode target;
        try {
            target = GameMode.byId(peMode.getId());
        } catch (Throwable t) {
            // Fallback by name
            try {
                target = GameMode.valueOf(peMode.name());
            } catch (Throwable t2) {
                return;
            }
        }
        VibMC server = VibMC.getInstance();
        if (server == null) return;
        boolean allowed = server.getOperatorManager().isOperator(player.getUuid())
                || server.getPluginManager().getPermissionManager().hasPermission(player, "vibmc.command.gamemode");
        if (!allowed) {
            player.setGameMode(player.getGameModeEnum());
            return;
        }
        player.setGameMode(target);
    }

    // --- Pick Block handling (vanilla PlayerInventory.addPickBlock) ---

    static void handlePickItem(ServerPlayer player, int protocolSlot) {
        if (player == null) return;
        // The PICK_ITEM slot is an inventory index; 40 addresses the off-hand on 1.9+ clients.
        if (protocolSlot == PICK_ITEM_OFFHAND_SLOT && supportsOffhandPick(player)) {
            ItemStack offhand = player.getOffhandItem();
            if (offhand == null || offhand.isEmpty()) return;
            int swappable = getSwappableHotbarSlot(player);
            ItemStack held = player.getInventory().getSlot(swappable);
            player.getInventory().setSlot(swappable, offhand.copy());
            player.setOffhandItem(held == null ? ItemStack.EMPTY : held.copy());
            player.setHeldItemSlot(swappable);
            sendHeldItemChange(player, swappable);
            player.sendInventory();
            player.broadcastEquipment();
            return;
        }
        int invSlot = pickItemSlotToInventorySlot(protocolSlot);
        if (invSlot < 0 || invSlot >= player.getInventory().getSize()) return;
        ItemStack source = player.getInventory().getSlot(invSlot);
        if (source.isEmpty()) return;
        if (isValidHotbarIndex(invSlot)) {
            player.setHeldItemSlot(invSlot);
            sendHeldItemChange(player, invSlot);
            player.sendInventory();
            player.broadcastEquipment();
            return;
        }
        swapSlotWithHotbar(player, invSlot);
        player.sendInventory();
        player.broadcastEquipment();
    }

    private static boolean supportsOffhandPick(ServerPlayer player) {
        com.github.retrooper.packetevents.protocol.player.ClientVersion version =
                player.getUser() == null ? null : player.getUser().getClientVersion();
        return version == null || !version.isOlderThan(
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_9);
    }

    static void handlePickItemFromBlock(ServerPlayer player, Vector3i pos, boolean includeData) {
        if (pos == null) return;
        net.vibmc.world.World world = player.getWorld();
        if (world == null) return;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (y < world.getMinY() || y >= world.getMaxY()) return;
        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState block = world.getBlockAt(x, y, z);
        if (block == null || Blocks.same(block, Blocks.state("air"))) return;
        com.github.retrooper.packetevents.protocol.player.ClientVersion version = player.getUser() == null
                ? com.github.retrooper.packetevents.protocol.player.ClientVersion.getLatest()
                : player.getUser().getClientVersion();
        ItemStack picked = blockToItem(block, version);
        if (picked.isEmpty()) return;

        boolean creative = player.getGameModeEnum() == GameMode.CREATIVE;
        int found = getSlotWithStack(player, picked);

        if (isValidHotbarIndex(found)) {
            player.setHeldItemSlot(found);
            sendHeldItemChange(player, found);
            player.sendInventory();
            player.broadcastEquipment();
            return;
        }

        if (found == -1) {
            if (!creative) {
                return;
            }
            int swappable = getSwappableHotbarSlot(player);
            ItemStack current = player.getInventory().getSlot(swappable);
            if (!current.isEmpty()) {
                int empty = getEmptySlot(player);
                if (empty != -1 && empty != swappable) {
                    player.getInventory().setSlot(empty, current);
                }
            }
            player.getInventory().setSlot(swappable, picked);
            player.setHeldItemSlot(swappable);
            sendHeldItemChange(player, swappable);
            player.sendInventory();
            player.broadcastEquipment();
            return;
        } else {
            int swappable = getSwappableHotbarSlot(player);
            ItemStack swappableStack = player.getInventory().getSlot(swappable);
            ItemStack slotStack = player.getInventory().getSlot(found);
            player.getInventory().setSlot(swappable, slotStack);
            player.getInventory().setSlot(found, swappableStack);
            player.setHeldItemSlot(swappable);
            sendHeldItemChange(player, swappable);
            player.sendInventory();
            player.broadcastEquipment();
        }
    }

    private static void handlePickItemFromEntity(ServerPlayer player, int entityId, boolean includeData) {
        // Not implemented – could give spawn egg in creative
    }

    // --- Vanilla inventory helpers ---

    private static final int PICK_ITEM_OFFHAND_SLOT = 40;

    /** PICK_ITEM slot indices are inventory slots, not player-window slots. */
    private static int pickItemSlotToInventorySlot(int protocolSlot) {
        return protocolSlot >= 0 && protocolSlot < net.vibmc.inventory.PlayerInventory.MAIN_SLOTS
                ? protocolSlot : -1;
    }

    private static boolean isValidHotbarIndex(int slot) {
        return slot >= 0 && slot < 9;
    }

    private static int getEmptySlot(ServerPlayer player) {
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            if (player.getInventory().getSlot(i).isEmpty()) return i;
        }
        return -1;
    }

    private static int getSlotWithStack(ServerPlayer player, ItemStack stack) {
        if (stack == null || stack.isEmpty()) return -1;
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            ItemStack other = player.getInventory().getSlot(i);
            if (other.isEmpty()) continue;
            if (other.getType() == stack.getType()) {
                return i;
            }
        }
        return -1;
    }

    private static int getSwappableHotbarSlot(ServerPlayer player) {
        int selected = player.getHeldItemSlot();
        for (int offset = 0; offset < 9; offset++) {
            int slot = (selected + offset) % 9;
            if (player.getInventory().getSlot(slot).isEmpty()) return slot;
        }
        for (int offset = 0; offset < 9; offset++) {
            int slot = (selected + offset) % 9;
            ItemStack stack = player.getInventory().getSlot(slot);
            if (!stack.isEmpty() && !isEnchanted(stack)) return slot;
        }
        return selected;
    }

    private static void swapSlotWithHotbar(ServerPlayer player, int slot) {
        int swappable = getSwappableHotbarSlot(player);
        ItemStack swappableStack = player.getInventory().getSlot(swappable);
        ItemStack slotStack = player.getInventory().getSlot(slot);
        player.getInventory().setSlot(swappable, slotStack);
        player.getInventory().setSlot(slot, swappableStack);
        player.setHeldItemSlot(swappable);
        sendHeldItemChange(player, swappable);
    }

    private static void sendHeldItemChange(ServerPlayer player, int slot) {
        try {
            player.getUser().sendPacket(
                    new com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHeldItemChange(slot));
        } catch (Throwable ignored) {
        }
    }

    private static boolean isEnchanted(ItemStack stack) {
        try {
            if (stack.getNBT() != null) {
                return stack.getNBT().getTags().containsKey("Enchantments") || stack.getNBT().getTags().containsKey("ench");
            }
            return stack.getComponent(com.github.retrooper.packetevents.protocol.component.ComponentTypes.ENCHANTMENTS).isPresent()
                    && !stack.getComponent(com.github.retrooper.packetevents.protocol.component.ComponentTypes.ENCHANTMENTS).get().isEmpty();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static ItemStack blockToItem(com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState block,
                                         com.github.retrooper.packetevents.protocol.player.ClientVersion version) {
        if (block == null) return ItemStack.EMPTY;
        com.github.retrooper.packetevents.protocol.world.states.type.StateType type = block.getType();
        if (type == null) return ItemStack.EMPTY;
        try {
            com.github.retrooper.packetevents.protocol.item.type.ItemType itemType =
                    com.github.retrooper.packetevents.protocol.item.type.ItemTypes.getTypePlacingState(type);
            if (itemType != null) {
                com.github.retrooper.packetevents.protocol.player.ClientVersion v = version == null
                        ? com.github.retrooper.packetevents.protocol.player.ClientVersion.getLatest() : version;
                return ItemStack.builder().type(itemType).amount(1).version(v).build();
            }
        } catch (Throwable ignored) {
        }
        try {
            String name = type.getName().toString();
            com.github.retrooper.packetevents.protocol.item.type.ItemType byName =
                    com.github.retrooper.packetevents.protocol.item.type.ItemTypes.getByName(name);
            if (byName != null) {
                com.github.retrooper.packetevents.protocol.player.ClientVersion v = version == null
                        ? com.github.retrooper.packetevents.protocol.player.ClientVersion.getLatest() : version;
                return ItemStack.builder().type(byName).amount(1).version(v).build();
            }
        } catch (Throwable ignored) {
        }
        try {
            com.github.retrooper.packetevents.protocol.player.ClientVersion v = version == null
                    ? com.github.retrooper.packetevents.protocol.player.ClientVersion.getLatest() : version;
            if (type == com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.WATER) {
                com.github.retrooper.packetevents.protocol.item.type.ItemType waterBucket =
                        com.github.retrooper.packetevents.protocol.item.type.ItemTypes.getByName("minecraft:water_bucket");
                if (waterBucket != null) return ItemStack.builder().type(waterBucket).amount(1).version(v).build();
            }
            if (type == com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.LAVA) {
                com.github.retrooper.packetevents.protocol.item.type.ItemType lavaBucket =
                        com.github.retrooper.packetevents.protocol.item.type.ItemTypes.getByName("minecraft:lava_bucket");
                if (lavaBucket != null) return ItemStack.builder().type(lavaBucket).amount(1).version(v).build();
            }
        } catch (Throwable ignored) {
        }
        return ItemStack.EMPTY;
    }

    /** Applies a hotbar selection only when it is inside the authoritative hotbar range. */
    static void handleHeldItemChange(ServerPlayer player, int slot) {
        if (player == null || slot < 0 || slot > 8) return;
        player.setHeldItemSlot(slot);
        player.broadcastEquipment();
    }
}
