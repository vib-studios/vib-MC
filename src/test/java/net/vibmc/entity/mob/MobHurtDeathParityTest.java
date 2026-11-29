package net.vibmc.entity.mob;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MobHurtDeathParityTest {

    @Test
    void endermanKilledByPlayerHitDoesNotTeleportAfterDeath() {
        World world = new World(42L, "mob-hurt-death-test");
        world.timeSystem().setTimeOfDay(18000L);
        world.weatherSystem().setWeather("clear");
        world.getChunk(0, 0);

        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        world.addEntity(enderman);
        ServerPlayer attacker = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        attacker.setPosition(8.5, 70, 9.5);
        world.addEntity(attacker);

        enderman.setHealth(1.0f);
        double x = enderman.getX();
        double y = enderman.getY();
        double z = enderman.getZ();

        assertTrue(enderman.hurt(1.0f, attacker), "fatal hit should apply");
        assertFalse(enderman.isAlive(), "enderman should be dead");
        assertEquals(x, enderman.getX(), 0.0001, "dead enderman should not teleport on X");
        assertEquals(y, enderman.getY(), 0.0001, "dead enderman should not teleport on Y");
        assertEquals(z, enderman.getZ(), 0.0001, "dead enderman should not teleport on Z");
    }
}
