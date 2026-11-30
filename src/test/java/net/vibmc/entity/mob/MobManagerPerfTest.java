package net.vibmc.entity.mob;

import net.vibmc.world.World;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards the per-tick dragon bookkeeping from regressing into a full mob scan. */
class MobManagerPerfTest {
    private static final class CountingMob extends Mob {
        private int typeCalls;

        CountingMob(World world, MobType type, double x, double y, double z) {
            super(world, type, x, y, z);
        }

        @Override
        public MobType type() {
            typeCalls++;
            return super.type();
        }

        @Override
        public boolean isAlive() {
            return true;
        }
    }

    @Test
    void tickSkipsDragonScanUntilDragonHasSpawned(@TempDir Path temp) throws Exception {
        World world = new World(4242L, "mob-manager-perf",
                new WorldStorage(temp.resolve("skip-scan").toString()));
        MobManager manager = new MobManager();
        CountingMob mob = registerCountingMob(manager, world);

        mob.typeCalls = 0;
        manager.tick();

        assertEquals(0, mob.typeCalls, "no mob types need inspecting before a dragon exists");
    }

    @Test
    void tickStillTracksDragonAfterItHasSpawned(@TempDir Path temp) throws Exception {
        World world = new World(4243L, "mob-manager-perf",
                new WorldStorage(temp.resolve("track-dragon").toString()));
        MobManager manager = new MobManager();
        CountingMob mob = registerCountingMob(manager, world);
        Field spawned = MobManager.class.getDeclaredField("dragonSpawned");
        spawned.setAccessible(true);
        spawned.setBoolean(manager, true);

        mob.typeCalls = 0;
        manager.tick();

        assertTrue(mob.typeCalls >= 1, "the post-spawn scan must still inspect living mobs");
        assertFalse(spawned.getBoolean(manager), "a dead dragon must clear the spawned flag");
    }

    private static CountingMob registerCountingMob(MobManager manager, World world) throws Exception {
        CountingMob mob = new CountingMob(world, MobType.COW, 0.5, 70.0, 0.5);
        Field mobsField = MobManager.class.getDeclaredField("mobs");
        mobsField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Integer, Mob> mobs = (Map<Integer, Mob>) mobsField.get(manager);
        mobs.put(mob.getEntityId(), mob);
        return mob;
    }
}
