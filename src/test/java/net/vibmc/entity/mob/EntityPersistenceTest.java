package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.item.ItemStack;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Mobs and dropped items survive a restart, with fresh runtime ids for the new session. */
class EntityPersistenceTest {
    @Test
    void mobAndItemStatesRoundTrip(@TempDir Path directory) throws IOException {
        WorldStorage storage = new WorldStorage(directory.resolve("world").toString());
        storage.prepare();
        World world = new World(42L, "entity-persistence", storage, WorldEnvironment.OVERWORLD);
        MobManager manager = new MobManager();

        Mob creeper = manager.spawn(world, MobType.CREEPER, 12.5, 70, -8.5);
        assertNotNull(creeper);
        creeper.restoreState(6.5f, true, false, 12, 12.0, 70.0, -8.0, false);
        UUID owner = UUID.randomUUID();
        ItemStack stack = ItemStack.builder().type(ItemTypes.DIAMOND).amount(3)
                .version(ClientVersion.V_1_12_2).build();
        ItemEntity drop = new ItemEntity(world, stack, 14.5, 71, -8.5, owner);
        drop.restoreAge(1234);
        world.addEntity(drop);

        assertEquals(2, storage.writeEntities(world.getEntities()));

        WorldStorage reloadedStorage = new WorldStorage(directory.resolve("world").toString());
        World reloaded = new World(42L, "entity-persistence", reloadedStorage,
                WorldEnvironment.OVERWORLD);
        MobManager reloadedManager = new MobManager();
        assertEquals(2, reloadedManager.restoreEntities(reloaded));

        Mob restoredCreeper = reloadedManager.getMobs().stream()
                .filter(mob -> mob.type() == MobType.CREEPER)
                .findFirst().orElse(null);
        assertNotNull(restoredCreeper);
        assertEquals(MobType.CREEPER, restoredCreeper.type());
        assertEquals(12.5, restoredCreeper.getX(), 0.0001);
        assertEquals(-8.5, restoredCreeper.getZ(), 0.0001);
        assertEquals(6.5f, restoredCreeper.getHealth(), 0.0001f);
        assertEquals(12, restoredCreeper.fuseTicks());
        assertFalse(reloaded.getEntities().isEmpty());

        ItemEntity restoredDrop = reloaded.getEntities().stream()
                .filter(entity -> entity instanceof ItemEntity)
                .map(entity -> (ItemEntity) entity)
                .findFirst().orElse(null);
        assertNotNull(restoredDrop);
        assertEquals(ItemTypes.DIAMOND, restoredDrop.stack().getType());
        assertEquals(3, restoredDrop.stack().getAmount());
        assertEquals(1234, restoredDrop.age());
        assertEquals(owner, restoredDrop.owner());
    }

    @Test
    void worldsWithoutEntitiesWriteNoEntityFile(@TempDir Path directory) throws IOException {
        WorldStorage storage = new WorldStorage(directory.resolve("empty").toString());
        storage.prepare();
        assertEquals(0, storage.writeEntities(new java.util.ArrayList<net.vibmc.entity.Entity>()));
        assertFalse(Files.exists(storage.worldDir().resolve("entities.dat")));
    }
}
