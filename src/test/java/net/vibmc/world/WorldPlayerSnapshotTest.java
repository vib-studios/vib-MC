package net.vibmc.world;

import net.vibmc.entity.Entity;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.entity.mob.Mob;
import net.vibmc.entity.mob.MobType;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards #1153: mob ticks must share one world entity scan instead of scanning per mob. */
class WorldPlayerSnapshotTest {
    private static final class CountingWorld extends World {
        int entityScans;

        CountingWorld(String path) {
            super(9001L, "player-snapshot-test", new WorldStorage(path));
        }

        @Override
        public List<Entity> getEntities() {
            entityScans++;
            return super.getEntities();
        }
    }

    @Test
    void oneWorldTickSharesASingleEntityScanAcrossMobs(@TempDir Path temp) {
        CountingWorld world = new CountingWorld(temp.resolve("shared-scan").toString());
        for (int i = 0; i < 4; i++) {
            world.addEntity(new Mob(world, MobType.COW, 0.5 + i, 70.0, 0.5));
        }

        world.entityScans = 0;
        world.tick(1L);

        assertTrue(world.entityScans <= 2,
                "four mob ticks should reuse one player snapshot, not scan per mob (got "
                        + world.entityScans + ")");
    }

    @Test
    void sameTickReadsReuseSnapshotAndNewTickRebuildsIt(@TempDir Path temp) {
        CountingWorld world = new CountingWorld(temp.resolve("tick-boundary").toString());
        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        world.addEntity(player);

        assertEquals(1, world.playersInWorld().size());
        int scansAfterFirstRead = world.entityScans;
        assertEquals(1, world.playersInWorld().size());
        assertEquals(scansAfterFirstRead, world.entityScans, "same-tick reads must reuse the scan");

        world.setWorldTime(world.getWorldTime() + 1);
        assertEquals(1, world.playersInWorld().size());
        assertTrue(world.entityScans > scansAfterFirstRead, "a new tick must rebuild the snapshot");
    }

    @Test
    void membershipChangesInvalidateSnapshotImmediately(@TempDir Path temp) {
        CountingWorld world = new CountingWorld(temp.resolve("membership").toString());
        assertTrue(world.playersInWorld().isEmpty());

        ServerPlayer player = new ServerPlayer(world, null, "Builder", UUID.randomUUID());
        world.addEntity(player);
        assertEquals(1, world.playersInWorld().size(), "a join must be visible without a tick");

        world.removeEntity(player);
        assertTrue(world.playersInWorld().isEmpty(), "a quit must not linger in the snapshot");
    }
}
