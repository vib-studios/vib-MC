package net.vibmc.command.commands;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.command.CommandSender;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.ItemEntity;
import net.vibmc.inventory.Inventory;
import net.vibmc.inventory.WindowSession;
import net.vibmc.player.PlayerManager;
import net.vibmc.server.VibMC;
import net.vibmc.server.util.Logger;
import net.vibmc.world.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GiveCommandTest {
    @TempDir
    Path playerData;

    private VibMC previousServer;

    @BeforeEach
    void stubServer() throws Exception {
        previousServer = VibMC.getInstance();
        VibMC server = (VibMC) Class.forName("sun.misc.Unsafe")
                .getMethod("allocateInstance", Class.class)
                .invoke(unsafe(), VibMC.class);
        setField(server, "logger", new Logger("test", false));
        setField(server, "playerManager", new PlayerManager(playerData));
        setField(VibMC.class, null, "instance", server);
    }

    @AfterEach
    void restoreServer() throws Exception {
        Field instance = VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, previousServer);
    }

    @Test
    void giveDropsOverflowWhenInventoryIsFull() throws Exception {
        World world = new World(9L, "give-test");
        ServerPlayer target = registerPlayer(world, "Target");
        for (int slot = 0; slot < target.getInventory().getSize(); slot++) {
            target.getInventory().setSlot(slot,
                    ItemStack.builder().type(ItemTypes.DIRT).amount(64).version(ClientVersion.V_1_12_2).build());
        }

        boolean ok = new GiveCommand().execute(new CommandSender("CONSOLE"), new String[]{"Target", "stone", "5"});

        assertTrue(ok);
        assertEquals(36 * 64, target.getInventory().countItem(ItemTypes.DIRT));
        assertEquals(0, target.getInventory().countItem(ItemTypes.STONE));
        long drops = world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e)
                .filter(e -> e.stack().getType() == ItemTypes.STONE)
                .count();
        assertEquals(1, drops, "overflow should be dropped as an item entity");
        ItemEntity drop = (ItemEntity) world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity && ((ItemEntity) e).stack().getType() == ItemTypes.STONE)
                .findFirst().orElseThrow(AssertionError::new);
        assertEquals(5, drop.stack().getAmount());
    }

    @Test
    void giveRefreshesOpenWindowInsteadOfDesyncingPlayerWindow() throws Exception {
        World world = new World(10L, "give-open-window");
        ServerPlayer target = registerPlayer(world, "Target");
        Inventory chest = new Inventory("Chest", 27);
        target.setOpenWindow(new WindowSession(3, WindowSession.Type.CHEST, chest, null, WindowSession.NO_BLOCK_POSITION));

        boolean ok = new GiveCommand().execute(new CommandSender("CONSOLE"), new String[]{"Target", "diamond", "3"});

        assertTrue(ok);
        assertEquals(3, target.getInventory().countItem(ItemTypes.DIAMOND));
        assertNotNull(target.getOpenWindow(), "giving items should not close an open container window");
    }

    @Test
    void giveAllowsAmountsAboveMaxStackSize() throws Exception {
        World world = new World(11L, "give-large");
        ServerPlayer target = registerPlayer(world, "Target");

        boolean ok = new GiveCommand().execute(new CommandSender("CONSOLE"), new String[]{"Target", "dirt", "128"});

        assertTrue(ok);
        assertEquals(128, target.getInventory().countItem(ItemTypes.DIRT));
        long drops = world.getEntities().stream()
                .filter(e -> e instanceof ItemEntity)
                .map(e -> (ItemEntity) e)
                .filter(e -> e.stack().getType() == ItemTypes.DIRT)
                .count();
        assertEquals(0, drops, "all 128 dirt should fit in empty inventory");
    }

    private ServerPlayer registerPlayer(World world, String name) throws Exception {
        ServerPlayer player = new ServerPlayer(world, null, name, UUID.randomUUID());
        world.addEntity(player);
        PlayerManager manager = VibMC.getInstance().getPlayerManager();
        @SuppressWarnings("unchecked")
        Map<UUID, ServerPlayer> players = (Map<UUID, ServerPlayer>) field(PlayerManager.class, manager, "players");
        @SuppressWarnings("unchecked")
        Map<String, ServerPlayer> byName = (Map<String, ServerPlayer>) field(PlayerManager.class, manager, "byName");
        players.put(player.getUuid(), player);
        byName.put(name.toLowerCase(Locale.ROOT), player);
        return player;
    }

    private static Object unsafe() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field field = unsafeClass.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return field.get(null);
    }

    private static Object field(Class<?> owner, Object target, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        setField(target.getClass(), target, name, value);
    }

    private static void setField(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
