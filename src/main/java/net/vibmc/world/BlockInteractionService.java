package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.EnderPearlEntity;
import net.vibmc.entity.mob.PrimedTntEntity;
import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemType;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.InteractionHand;
import com.github.retrooper.packetevents.protocol.sound.Sound;
import com.github.retrooper.packetevents.protocol.sound.SoundCategory;
import com.github.retrooper.packetevents.protocol.sound.Sounds;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.Hinge;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import com.github.retrooper.packetevents.protocol.world.states.type.StateValue;
import net.vibmc.network.packetevents.PacketEventsStateMappings;
import net.vibmc.player.GameMode;
import net.vibmc.server.VibMC;

import java.util.List;

/** Applies client block actions to authoritative world/chunk state. */
public final class BlockInteractionService {
    private static final int[][] FACE_OFFSETS = {
            {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
    };

    private BlockInteractionService() {}

    /** Right-click with no block targeted, defaulting to the main hand for legacy packets. */
    public static void useItem(ServerPlayer player) {
        useItem(player, InteractionHand.MAIN_HAND);
    }

    /**
     * Eats the food in the given hand. The client plays its own use animation, so the server
     * applies the whole food value at once and plays the eat/burp sounds for nearby players.
     */
    public static void useItem(ServerPlayer player, InteractionHand hand) {
        useItem(player, hand, player.getYaw(), player.getPitch());
    }

    public static void useItem(ServerPlayer player, InteractionHand hand, float yaw, float pitch) {
        if (player.getGameModeEnum() == GameMode.SPECTATOR) return;
        ItemStack held = heldItem(player, hand);
        if (held.getType() == ItemTypes.ENDER_PEARL) {
            throwPearl(player, hand, yaw, pitch);
            return;
        }
        if (!net.vibmc.inventory.Foods.isFood(held)) return;
        if (player.getFoodLevel() >= 20 && player.getGameModeEnum() != GameMode.CREATIVE
                && held.getType() != ItemTypes.GOLDEN_APPLE) return;
        player.setFoodLevel(player.getFoodLevel() + net.vibmc.inventory.Foods.nutrition(held));
        player.setFoodSaturation(player.getFoodSaturation() + net.vibmc.inventory.Foods.saturation(held));
        player.sendHealth();
        if (player.getGameModeEnum() != GameMode.CREATIVE) {
            consumeHeldItem(player, hand);
            player.sendInventory();
        }
        Effects.sound(player.getWorld(), player.getX(), player.getY(), player.getZ(),
                Sounds.ENTITY_GENERIC_EAT, SoundCategory.PLAYER, 0.9f, 1.0f);
        Effects.sound(player.getWorld(), player.getX(), player.getY(), player.getZ(),
                Sounds.ENTITY_PLAYER_BURP, SoundCategory.PLAYER, 0.5f, 1.0f);
    }

    private static void throwPearl(ServerPlayer player, InteractionHand hand, float yaw, float pitch) {
        World world = player.getWorld();
        if (world == null) return;
        if (player.getGameModeEnum() == GameMode.CREATIVE) {
            // Creative keeps the stack but still gets to throw the projectile.
        } else {
            consumeHeldItem(player, hand);
            player.sendInventory();
        }
        Effects.sound(world, player.getX(), player.getY() + 1.6, player.getZ(),
                Sounds.ENTITY_ENDER_PEARL_THROW, SoundCategory.PLAYER, 1.0f, 1.0f);
        EnderPearlEntity pearl = new EnderPearlEntity(world, player, yaw, pitch);
        world.addEntity(pearl);
        EnderPearlEntity.spawnToViewers(pearl);
    }

    private static ItemStack heldItem(ServerPlayer player, InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND ? player.getOffhandItem()
                : player.getInventory().getSlot(player.getHeldItemSlot());
    }

    private static void consumeHeldItem(ServerPlayer player, InteractionHand hand) {
        if (hand == InteractionHand.OFF_HAND) {
            ItemStack held = player.getOffhandItem();
            if (held.isEmpty()) return;
            ItemStack left = held.copy();
            left.setAmount(held.getAmount() - 1);
            player.setOffhandItem(left.getAmount() <= 0 ? ItemStack.EMPTY : left);
        } else {
            player.getInventory().removeItem(player.getHeldItemSlot(), 1);
        }
    }

    /** Replaces the used stack with its container item, keeping any remainder in the inventory. */
    private static void replaceHeldItem(ServerPlayer player, InteractionHand hand, ItemStack replacement) {
        if (player.getGameModeEnum() == GameMode.CREATIVE) return;
        ItemStack held = heldItem(player, hand);
        if (held.getAmount() <= 1) {
            setHeldItem(player, hand, replacement);
            return;
        }
        consumeHeldItem(player, hand);
        int leftover = player.getInventory().addItem(replacement);
        if (leftover > 0) {
            World world = player.getWorld();
            if (world != null) {
                int maxStack = Math.max(1, replacement.getType().getMaxAmount());
                int toDrop = leftover;
                while (toDrop > 0) {
                    int dropAmount = Math.min(maxStack, toDrop);
                    ItemStack drop = replacement.copy();
                    drop.setAmount(dropAmount);
                    net.vibmc.entity.mob.ItemEntity item = new net.vibmc.entity.mob.ItemEntity(
                            world, drop, player.getX(), player.getY() + 0.5, player.getZ(), player.getUuid());
                    world.addEntity(item);
                    net.vibmc.entity.mob.ItemEntity.spawnToViewers(item);
                    toDrop -= dropAmount;
                }
            }
        }
    }

    private static void setHeldItem(ServerPlayer player, InteractionHand hand, ItemStack item) {
        if (hand == InteractionHand.OFF_HAND) player.setOffhandItem(item);
        else player.getInventory().setSlot(player.getHeldItemSlot(), item);
    }

    /**
     * Block packets carry whatever coordinates the client likes. Without this a modified client
     * could break, place or open containers anywhere in the world, and every probe of an
     * unvisited position would generate and keep a chunk. Measured from the eyes to the block
     * centre, with slack over the vanilla reach so lag at the edge is not rejected.
     */
    static boolean withinReach(ServerPlayer player, int x, int y, int z) {
        if (player == null || player.getWorld() == null) return false;
        if (y < player.getWorld().getMinY() || y >= player.getWorld().getMaxY()) return false;
        double limit = player.getGameModeEnum() == GameMode.CREATIVE ? 7.0 : 6.0;
        double dx = x + 0.5 - player.getX();
        double dy = y + 0.5 - (player.getY() + 1.62);
        double dz = z + 0.5 - player.getZ();
        return dx * dx + dy * dy + dz * dz <= limit * limit;
    }

    /**
     * Only a tangible replaceable block (grass, snow, fire, ...) is overwritten by placing
     * into the clicked position. Air and fluids are not clickable targets: a client that
     * reports either is aiming through them at a face, so the block goes next to the click.
     */
    private static boolean isReplaceableTarget(WrappedBlockState state) {
        return Blocks.inTag(state, BlockTags.REPLACEABLE) && !Blocks.inTag(state, BlockTags.AIR) && !(state != null && state.isFluid());
    }

    /** Spectators and adventure players cannot change blocks, as in vanilla. */
    private static boolean canModifyBlocks(ServerPlayer player) {
        GameMode mode = player.getGameModeEnum();
        return mode != GameMode.SPECTATOR && mode != GameMode.ADVENTURE;
    }

    public static void dig(ServerPlayer player, int status, int x, int y, int z) {
        if (!canModifyBlocks(player) || !withinReach(player, x, y, z)) return;
        World world = player.getWorld();
        WrappedBlockState existing = world.getBlockAt(x, y, z);
        boolean complete = status == 2 || (status == 0
                && (player.getGameModeEnum() == GameMode.CREATIVE || Blocks.inTag(existing, BlockTags.FIRE)));
        if (!complete) return;
        if (Blocks.inTag(existing, BlockTags.AIR) || Blocks.isNamed(existing, "bedrock")) return;
        // A door is one logical block split across two coordinates. Break both halves even
        // when the client reports only the half it targeted, but keep the single block drop.
        WrappedBlockState partner = null;
        int partnerY = y;
        if (isDoor(existing) && existing.hasProperty(StateValue.HALF)) {
            partnerY = half(existing) == Half.UPPER ? y - 1 : y + 1;
            WrappedBlockState other = world.getBlockAt(x, partnerY, z);
            if (isDoor(other) && other.getType() == existing.getType()
                    && half(other) != half(existing)) partner = other;
        }
        if (!world.setBlockAndUpdate(x, y, z, Blocks.state("air"))) return;
        Effects.blockBreak(world, x, y, z, existing);
        if (partner != null && world.setBlockAndUpdate(x, partnerY, z, Blocks.state("air"))) {
            Effects.blockBreak(world, x, partnerY, z, partner);
        }
        // Anyone still looking into this container would otherwise keep a live handle to its
        // inventory and could take the contents out again after the breaker received them.
        closeViewers(world, x, y, z);
        // Containers have no block/item form yet, so hand their contents to the breaker
        // rather than destroying them. Ordinary block drops become real item entities below.
        net.vibmc.inventory.Inventory container = world.blockEntities().remove(x, y, z);
        if (container != null) {
            for (ItemStack stored : container.getSlots()) {
                if (stored.isEmpty()) continue;
                int leftover = player.getInventory().addItem(stored);
                if (leftover > 0) {
                    int maxStack = Math.max(1, stored.getType().getMaxAmount());
                    int toDrop = leftover;
                    while (toDrop > 0) {
                        int dropAmount = Math.min(maxStack, toDrop);
                        ItemStack drop = stored.copy();
                        drop.setAmount(dropAmount);
                        net.vibmc.entity.mob.ItemEntity item = new net.vibmc.entity.mob.ItemEntity(
                                world, drop, x + 0.5, y + 0.5, z + 0.5, player.getUuid());
                        world.addEntity(item);
                        net.vibmc.entity.mob.ItemEntity.spawnToViewers(item);
                        toDrop -= dropAmount;
                    }
                }
            }
            container.clear();
        }
        if (player.getGameModeEnum() == GameMode.CREATIVE) { player.sendInventory(); return; }
        ItemStack held = player.getInventory().getSlot(player.getHeldItemSlot());
        ClientVersion version = player.getUser() == null ? ClientVersion.getLatest()
                : player.getUser().getClientVersion();
        BlockDrops.spawnDrop(world, x, y, z, existing, held, version, player.getUuid());
        damageTool(player, held);
        player.addExhaustion(0.005f);
        player.sendInventory();
    }

    /** Tools lose a point of durability per block and break when they run out. */
    private static void damageTool(ServerPlayer player, ItemStack held) {
        if (held == null || held.isEmpty() || held.getMaxDamage() <= 0) return;
        if (BlockDrops.heldTier(held) == BlockDrops.Tier.NONE
                && net.vibmc.inventory.Weapons.attackDamage(held) <= 1.0f) return;
        held.setDamageValue(held.getDamageValue() + 1);
        if (held.getDamageValue() >= held.getMaxDamage()) {
            player.getInventory().setSlot(player.getHeldItemSlot(), ItemStack.EMPTY);
            player.broadcastEquipment();
            return;
        }
        player.getInventory().setSlot(player.getHeldItemSlot(), held);
    }

    /**
     * Drops container contents at a block position as item entities. Used when no player should
     * receive the contents directly, such as explosions or block updates.
     */
    public static void dropContainerContents(World world, int x, int y, int z) {
        closeViewers(world, x, y, z);
        net.vibmc.inventory.Inventory container = world.blockEntities().remove(x, y, z);
        if (container == null) return;
        for (ItemStack stored : container.getSlots()) {
            if (stored.isEmpty()) continue;
            net.vibmc.entity.mob.ItemEntity item = new net.vibmc.entity.mob.ItemEntity(
                    world, stored.copy(), x + 0.5, y + 0.5, z + 0.5, null);
            world.addEntity(item);
            net.vibmc.entity.mob.ItemEntity.spawnToViewers(item);
        }
        container.clear();
    }

    /** Closes the window of every player who has the container at this position open. */
    private static void closeViewers(World world, int x, int y, int z) {
        VibMC server = VibMC.getInstance();
        if (server == null) return;
        long position = net.vibmc.world.BlockEntities.pack(x, y, z);
        for (ServerPlayer viewer : server.getPlayerManager().getOnlinePlayers()) {
            net.vibmc.inventory.WindowSession window = viewer.getOpenWindow();
            if (window == null || viewer.getWorld() != world || window.blockPosition() != position) continue;
            net.vibmc.inventory.WindowService.close(viewer, true);
        }
    }

    /** Legacy entry point; modern packets supply the hand that was actually used. */
    public static void place(ServerPlayer player, int clickedX, int clickedY, int clickedZ, int face) {
        place(player, clickedX, clickedY, clickedZ, face, InteractionHand.MAIN_HAND);
    }

    public static void place(ServerPlayer player, int clickedX, int clickedY, int clickedZ, int face,
                             InteractionHand hand) {
        World world = player.getWorld();
        // 1.8-1.12.2 have no Use Item packet: right-clicking the air arrives here with an
        // out-of-range face, which is how eating reaches the server on those versions.
        boolean airClick = face < 0 || face >= FACE_OFFSETS.length;
        ItemStack held = heldItem(player, hand);
        // Throwing takes priority over interacting with whatever block was clicked.
        if (held.getType() == ItemTypes.ENDER_PEARL) {
            useItem(player, hand, player.getYaw(), player.getPitch());
            return;
        }
        if (!airClick && !withinReach(player, clickedX, clickedY, clickedZ)) return;
        if (!airClick && openContainer(player, world, clickedX, clickedY, clickedZ, hand)) return;
        if (!airClick && interactWithBlock(player, world, clickedX, clickedY, clickedZ, hand)) return;
        if (held.isEmpty()) return;
        if (airClick) { useItem(player, hand); return; }
        if (!canModifyBlocks(player)) return;
        // Modern clients only send USE_ITEM for air clicks. A food item has no block to place,
        // so a right-click against any ordinary block still has to count as eating.
        if (net.vibmc.inventory.Foods.isFood(held)) {
            useItem(player, hand);
            return;
        }
        if (face >= 0 && face < FACE_OFFSETS.length && useBucket(player, world, hand,
                clickedX, clickedY, clickedZ, face)) return;
        if (held.getType() == ItemTypes.ENDER_EYE) {
            WrappedBlockState clicked = world.getBlockAt(clickedX, clickedY, clickedZ);
            if (Blocks.isNamed(clicked, "end_portal_frame")
                    && clicked.hasProperty(StateValue.EYE) && !clicked.isEye()) {
                List<int[]> activated = PortalDetector.insertEyeAndActivate(world, clickedX, clickedY, clickedZ);
                broadcast(world, clickedX, clickedY, clickedZ, world.getBlockAt(clickedX, clickedY, clickedZ));
                for (int[] position : activated) broadcast(world, position[0], position[1], position[2], Blocks.state("end_portal"));
                if (player.getGameModeEnum() != GameMode.CREATIVE) { consumeHeldItem(player, hand); player.sendInventory(); }
                return;
            }
        }
        if (held.getType() == ItemTypes.FLINT_AND_STEEL) {
            lightFire(player, world, hand, clickedX, clickedY, clickedZ, face);
            return;
        }
        if (face < 0 || face >= FACE_OFFSETS.length) { useItem(player, hand); return; }
        WrappedBlockState block = blockFor(held);
        if (Blocks.inTag(block, BlockTags.AIR)) return;
        block = orientForPlacement(block, player, face);
        WrappedBlockState clickedBlock = world.getBlockAt(clickedX, clickedY, clickedZ);
        int x, y, z;
        if (isReplaceableTarget(clickedBlock)) {
            x = clickedX;
            y = clickedY;
            z = clickedZ;
        } else {
            int[] offset = FACE_OFFSETS[face];
            x = clickedX + offset[0];
            y = clickedY + offset[1];
            z = clickedZ + offset[2];
        }
        if (y < world.getMinY() || y >= world.getMaxY()) return;
        int playerX=(int)Math.floor(player.getX()),playerZ=(int)Math.floor(player.getZ());
        int feetY=(int)Math.floor(player.getY());
        if(x==playerX&&z==playerZ&&(y==feetY||y==feetY+1))return;
        WrappedBlockState replaced = world.getBlockAt(x, y, z);
        if (!Blocks.inTag(replaced, BlockTags.REPLACEABLE)) return;
        if (isDoor(block)) {
            if (x == playerX && z == playerZ && (y + 1 == feetY || y + 1 == feetY + 1)) return;
            placeDoor(player, world, hand, x, y, z, block);
            return;
        }
        if (isFenceGate(block)) setFenceGateInWall(world, x, y, z, block);
        if (world.setBlockAndUpdate(x, y, z, block)) {
            if (!Blocks.inTag(replaced, BlockTags.AIR) && !(replaced != null && replaced.isFluid()) && !Blocks.inTag(replaced, BlockTags.FIRE)) {
                BlockDrops.spawnDrop(world, x, y, z, replaced, null, player.getUuid());
            }
            Effects.blockPlace(world, x, y, z, block);
            if (player.getGameModeEnum() != GameMode.CREATIVE) {
                consumeHeldItem(player, hand);
                player.sendInventory();
            }
        }
    }



    /** Right-clicking a chest, crafting table, or furnace opens its window. */
    private static boolean openContainer(ServerPlayer player, World world, int x, int y, int z,
                                         InteractionHand hand) {
        if (player.getGameModeEnum() == GameMode.SPECTATOR) return false;
        WrappedBlockState clicked = world.getBlockAt(x, y, z);
        if (player.isSneaking() && !heldItem(player, hand).isEmpty()) return false;
        net.vibmc.inventory.WindowSession session;
        if (Blocks.isNamed(clicked, "chest")) {
            net.vibmc.inventory.Inventory contents = world.blockEntities()
                    .container(x, y, z, "Chest", net.vibmc.world.BlockEntities.CHEST_SIZE);
            session = new net.vibmc.inventory.WindowSession(player.nextWindowId(),
                    net.vibmc.inventory.WindowSession.Type.CHEST, contents, null,
                    net.vibmc.world.BlockEntities.pack(x, y, z));
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    com.github.retrooper.packetevents.protocol.sound.Sounds.BLOCK_CHEST_OPEN,
                    SoundCategory.BLOCK, 0.5f, 1.0f);
        } else if (Blocks.isNamed(clicked, "furnace")) {
            session = new net.vibmc.inventory.WindowSession(player.nextWindowId(),
                    net.vibmc.inventory.WindowSession.Type.FURNACE,
                    world.blockEntities().furnace(x, y, z).slots(), null,
                    net.vibmc.world.BlockEntities.pack(x, y, z));
        } else if (Blocks.isNamed(clicked, "crafting_table")) {
            session = new net.vibmc.inventory.WindowSession(player.nextWindowId(),
                    net.vibmc.inventory.WindowSession.Type.CRAFTING_TABLE, null,
                    world.blockEntities().craftingTable(x, y, z),
                    net.vibmc.world.BlockEntities.pack(x, y, z));
        } else {
            return false;
        }
        net.vibmc.inventory.WindowService.open(player, session);
        return true;
    }

    /** Doors, trapdoors, and fence gates are interactive blocks, not items to be placed over. */
    private static boolean interactWithBlock(ServerPlayer player, World world, int x, int y, int z,
                                             InteractionHand hand) {
        if (!canModifyBlocks(player)) return false;
        if (player.isSneaking() && !heldItem(player, hand).isEmpty()) return false;
        WrappedBlockState clicked = world.getBlockAt(x, y, z);
        if (isDoor(clicked)) {
            if (Blocks.isNamed(clicked, "iron_door")) return false;
            int lowerY = half(clicked) == Half.UPPER ? y - 1 : y;
            WrappedBlockState lower = world.getBlockAt(x, lowerY, z);
            WrappedBlockState upper = world.getBlockAt(x, lowerY + 1, z);
            if (!isDoor(lower) || !isDoor(upper)) return true;
            boolean open = !isOpen(lower);
            world.setBlockAndUpdate(x, lowerY, z, withOpen(lower, open));
            world.setBlockAndUpdate(x, lowerY + 1, z, withOpen(upper, open));
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    open ? Sounds.BLOCK_WOODEN_DOOR_OPEN : Sounds.BLOCK_WOODEN_DOOR_CLOSE,
                    SoundCategory.BLOCK, 0.5f, 1.0f);
            return true;
        }
        if (isTrapdoor(clicked)) {
            if (Blocks.isNamed(clicked, "iron_trapdoor")) return false;
            boolean open = !isOpen(clicked);
            world.setBlockAndUpdate(x, y, z, withOpen(clicked, open));
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    open ? Sounds.BLOCK_WOODEN_TRAPDOOR_OPEN : Sounds.BLOCK_WOODEN_TRAPDOOR_CLOSE,
                    SoundCategory.BLOCK, 0.5f, 1.0f);
            return true;
        }
        if (isFenceGate(clicked)) {
            boolean open = !isOpen(clicked);
            world.setBlockAndUpdate(x, y, z, withOpen(clicked, open));
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    open ? Sounds.BLOCK_FENCE_GATE_OPEN : Sounds.BLOCK_FENCE_GATE_CLOSE,
                    SoundCategory.BLOCK, 0.5f, 1.0f);
            return true;
        }
        return false;
    }

    private static WrappedBlockState withOpen(WrappedBlockState state, boolean open) {
        WrappedBlockState copy = state.clone();
        if (copy.hasProperty(StateValue.OPEN)) copy.setOpen(open);
        return copy;
    }

    private static boolean isOpen(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.OPEN) && state.isOpen();
    }

    private static Half half(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.HALF) ? state.getHalf() : Half.LOWER;
    }

    private static boolean isDoor(WrappedBlockState state) {
        if (state == null || !state.getType().getName().endsWith("_door")) return false;
        return !state.getType().getName().contains("trapdoor");
    }

    private static boolean isTrapdoor(WrappedBlockState state) {
        return state != null && state.getType().getName().endsWith("_trapdoor");
    }

    private static boolean isFenceGate(WrappedBlockState state) {
        return state != null && state.getType().getName().endsWith("_fence_gate");
    }

    private static boolean isWall(WrappedBlockState state) {
        return state != null && state.getType().getName().endsWith("_wall");
    }

    private static void placeDoor(ServerPlayer player, World world, InteractionHand hand,
                                  int x, int y, int z, WrappedBlockState block) {
        if (y + 1 >= world.getMaxY() || !Blocks.inTag(world.getBlockAt(x, y + 1, z), BlockTags.REPLACEABLE)) return;
        WrappedBlockState previousLower = world.getBlockAt(x, y, z);
        WrappedBlockState lower = block.clone();
        lower.setHalf(Half.LOWER);
        WrappedBlockState upper = block.clone();
        upper.setHalf(Half.UPPER);
        if (upper.hasProperty(StateValue.HINGE)) upper.setHinge(Hinge.LEFT);
        boolean lowerPlaced = world.setBlockAndUpdate(x, y, z, lower);
        if (!lowerPlaced) return;
        boolean upperPlaced = world.setBlockAndUpdate(x, y + 1, z, upper);
        if (!upperPlaced) {
            world.setBlockAndUpdate(x, y, z, previousLower);
            return;
        }
        Effects.blockPlace(world, x, y, z, lower);
        if (player.getGameModeEnum() != GameMode.CREATIVE) {
            consumeHeldItem(player, hand);
            player.sendInventory();
        }
    }

    private static void setFenceGateInWall(World world, int x, int y, int z, WrappedBlockState gate) {
        if (!gate.hasProperty(StateValue.IN_WALL)) return;
        boolean wall = isWall(world.getBlockAt(x, y, z - 1)) || isWall(world.getBlockAt(x, y, z + 1));
        gate.setInWall(wall);
    }

    /** Flint and steel lights the clicked face and still ignites valid portal frames. */
    private static void lightFire(ServerPlayer player, World world, InteractionHand hand,
                                  int x, int y, int z, int face) {
        WrappedBlockState clicked = world.getBlockAt(x, y, z);
        if (Blocks.isNamed(clicked, "tnt")) {
            PrimedTntEntity.prime(world, x, y, z, PrimedTntEntity.FUSE_TICKS);
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    Sounds.ITEM_FLINTANDSTEEL_USE, SoundCategory.PLAYER, 1.0f, 1.0f);
            if (player.getGameModeEnum() != GameMode.CREATIVE) {
                damageHeldItem(player, hand);
                player.sendInventory();
            }
            return;
        }
        List<int[]> activated = PortalDetector.activateNear(world, x, y, z);
        boolean used = false;
        for (int[] position : activated) broadcast(world, position[0], position[1], position[2], Blocks.state("nether_portal"));
        if (activated.isEmpty() && face >= 0 && face < FACE_OFFSETS.length) {
            int[] offset = FACE_OFFSETS[face];
            int fx = x + offset[0], fy = y + offset[1], fz = z + offset[2];
            if (Blocks.inTag(world.getBlockAt(fx, fy, fz), BlockTags.REPLACEABLE)) {
                WrappedBlockState fire = Blocks.state("fire").clone();
                if (fire.hasProperty(StateValue.AGE)) fire.setAge(0);
                if (world.setBlockAndUpdate(fx, fy, fz, fire)) {
                    Effects.blockPlace(world, fx, fy, fz, fire);
                    used = true;
                }
            }
        }
        if (!used && activated.isEmpty()) return;
        if (player.getGameModeEnum() != GameMode.CREATIVE) {
            damageHeldItem(player, hand);
            player.sendInventory();
        }
    }

    private static void damageHeldItem(ServerPlayer player, InteractionHand hand) {
        ItemStack held = heldItem(player, hand);
        if (held.isEmpty()) return;
        held.setDamageValue(held.getDamageValue() + 1);
        if (held.getMaxDamage() > 0 && held.getDamageValue() >= held.getMaxDamage()) held.setAmount(0);
        setHeldItem(player, hand, held.isEmpty() ? ItemStack.EMPTY : held);
    }

    /** Places or picks up a fluid source with a bucket, including the offhand. */
    private static boolean useBucket(ServerPlayer player, World world, InteractionHand hand,
                                     int x, int y, int z, int face) {
        ItemStack held = heldItem(player, hand);
        if (held.getType() == ItemTypes.BUCKET) {
            WrappedBlockState clicked = world.getBlockAt(x, y, z);
            ItemType filled = null;
            if (Blocks.isNamed(clicked, "water") && fluidLevelOf(clicked) == 0) filled = ItemTypes.WATER_BUCKET;
            else if (Blocks.isNamed(clicked, "lava") && fluidLevelOf(clicked) == 0) filled = ItemTypes.LAVA_BUCKET;
            if (filled == null) return false;
            if (!world.setBlockAndUpdate(x, y, z, Blocks.state("air"))) return false;
            replaceHeldItem(player, hand, ItemStack.builder().type(filled).amount(1)
                    .version(PacketEventsStateMappings.STATE_VERSION).build());
            Effects.sound(world, x + 0.5, y + 0.5, z + 0.5,
                    filled == ItemTypes.WATER_BUCKET ? Sounds.ITEM_BUCKET_FILL : Sounds.ITEM_BUCKET_FILL_LAVA,
                    SoundCategory.BLOCK, 1.0f, 1.0f);
            player.sendInventory();
            return true;
        }
        WrappedBlockState fluid = null;
        Sound sound = null;
        if (held.getType() == ItemTypes.WATER_BUCKET) {
            fluid = Blocks.state("water");
            sound = Sounds.ITEM_BUCKET_EMPTY;
        } else if (held.getType() == ItemTypes.LAVA_BUCKET) {
            fluid = Blocks.state("lava");
            sound = Sounds.ITEM_BUCKET_EMPTY_LAVA;
        }
        if (fluid == null) return false;
        WrappedBlockState clicked = world.getBlockAt(x, y, z);
        int tx, ty, tz;
        if (isReplaceableTarget(clicked)) {
            tx = x; ty = y; tz = z;
        } else {
            int[] offset = FACE_OFFSETS[face];
            tx = x + offset[0];
            ty = y + offset[1];
            tz = z + offset[2];
        }
        if (ty < world.getMinY() || ty >= world.getMaxY()) return false;
        int playerX = (int) Math.floor(player.getX()), playerZ = (int) Math.floor(player.getZ());
        int feetY = (int) Math.floor(player.getY());
        if (tx == playerX && tz == playerZ && (ty == feetY || ty == feetY + 1)) return false;
        WrappedBlockState target = world.getBlockAt(tx, ty, tz);
        if (!Blocks.inTag(target, BlockTags.REPLACEABLE) || (target != null && target.isFluid())) return false;
        WrappedBlockState placed = fluidWithLevel(fluid, 0);
        if (!world.setBlockAndUpdate(tx, ty, tz, placed)) return false;
        Effects.blockPlace(world, tx, ty, tz, placed);
        replaceHeldItem(player, hand, ItemStack.builder().type(ItemTypes.BUCKET).amount(1)
                .version(PacketEventsStateMappings.STATE_VERSION).build());
        Effects.sound(world, tx + 0.5, ty + 0.5, tz + 0.5, sound, SoundCategory.BLOCK, 1.0f, 1.0f);
        player.sendInventory();
        return true;
    }

    private static void broadcast(World world, int x, int y, int z, WrappedBlockState block) {
        VibMC server = VibMC.getInstance();
        if (server != null) server.getPlayerManager().broadcastBlockChange(world, x, y, z, block);
    }

    private static WrappedBlockState blockFor(ItemStack held) {
        if(held==null||held.isEmpty())return Blocks.state("air");
        ItemType type=held.getType();
        StateType placed=type.getPlacedType();
        if(placed==null||placed.isAir())return Blocks.state("air");
        // Legacy stacks carry the variant in four metadata bits. Resolve that combined id
        // through the 1.12.2 state registry, then promote the resulting block type to the
        // authoritative registry so modern properties are available.
        int legacyData=held.getLegacyData();
        if(legacyData>0&&legacyData<=15) {
            int legacyId=type.getId(ClientVersion.V_1_12_2);
            if(legacyId>=0) {
                WrappedBlockState legacy=WrappedBlockState.getByGlobalId(
                        ClientVersion.V_1_12_2, (legacyId<<4)|legacyData, true);
                if(legacy!=null&&!legacy.getType().isAir())placed=legacy.getType();
            }
        }
        WrappedBlockState state=WrappedBlockState.getDefaultState(
                PacketEventsStateMappings.STATE_VERSION, placed);
        return state==null?Blocks.state("air"):PacketEventsStateMappings.state(state, PacketEventsStateMappings.STATE_VERSION);
    }

    /** Applies the common vanilla orientation properties using PE's typed state API. */
    private static WrappedBlockState orientForPlacement(WrappedBlockState original,
                                                          ServerPlayer player, int faceId) {
        WrappedBlockState state=original.clone();
        com.github.retrooper.packetevents.protocol.world.BlockFace clicked=
                com.github.retrooper.packetevents.protocol.world.BlockFace.getLegacyBlockFaceByValue(faceId);
        com.github.retrooper.packetevents.protocol.world.BlockFace playerFacing=horizontalFacing(player.getYaw());

        if(state.hasProperty(StateValue.AXIS)){
            com.github.retrooper.packetevents.protocol.world.states.enums.Axis axis;
            switch(clicked){
                case EAST:case WEST:axis=com.github.retrooper.packetevents.protocol.world.states.enums.Axis.X;break;
                case NORTH:case SOUTH:axis=com.github.retrooper.packetevents.protocol.world.states.enums.Axis.Z;break;
                default:axis=com.github.retrooper.packetevents.protocol.world.states.enums.Axis.Y;
            }
            state.setAxis(axis);
        }
        if(state.hasProperty(StateValue.FACING)){
            state.setFacing(playerFacing);
        }
        if(state.hasProperty(StateValue.HALF)){
            state.setHalf(clicked==com.github.retrooper.packetevents.protocol.world.BlockFace.DOWN
                    ?Half.UPPER:Half.LOWER);
        }
        if(state.hasProperty(StateValue.ROTATION)){
            int rotation=Math.floorMod((int)Math.floor((player.getYaw()+180.0f)*16.0f/360.0f+0.5f),16);
            state.setRotation(rotation);
        }
        if(state.hasProperty(StateValue.HINGE))state.setHinge(Hinge.LEFT);
        if(state.hasProperty(StateValue.OPEN))state.setOpen(false);
        if(state.hasProperty(StateValue.POWERED))state.setPowered(false);
        if(state.hasProperty(StateValue.AGE))state.setAge(0);
        return state;
    }

    private static com.github.retrooper.packetevents.protocol.world.BlockFace horizontalFacing(float yaw){
        int direction=Math.floorMod((int)Math.floor(yaw/90.0f+0.5f),4);
        com.github.retrooper.packetevents.protocol.world.BlockFace looking;
        switch(direction){
            case 1:looking=com.github.retrooper.packetevents.protocol.world.BlockFace.WEST;break;
            case 2:looking=com.github.retrooper.packetevents.protocol.world.BlockFace.NORTH;break;
            case 3:looking=com.github.retrooper.packetevents.protocol.world.BlockFace.EAST;break;
            default:looking=com.github.retrooper.packetevents.protocol.world.BlockFace.SOUTH;
        }
        return looking.getOppositeFace();
    }

    private static int fluidLevelOf(WrappedBlockState state) {
        return state != null && state.hasProperty(StateValue.LEVEL) ? state.getLevel() : 0;
    }


    private static WrappedBlockState fluidWithLevel(WrappedBlockState fluid, int level) {
        WrappedBlockState copy = fluid.clone();
        copy.setLevel(Math.max(0, Math.min(15, level)));
        return copy;
    }

}
