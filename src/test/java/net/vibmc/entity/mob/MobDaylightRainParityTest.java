package net.vibmc.entity.mob;

import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

class MobDaylightRainParityTest {

    @Test
    void undeadMobsDoNotBurnInDaylightRain() throws Exception {
        World world = new World(42L, "undead-rain-daylight-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.weatherSystem().setWeather("rain");
        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);

        for (int tick = 0; tick < 25; tick++) zombie.tick();

        Field onFire = Mob.class.getDeclaredField("onFire");
        onFire.setAccessible(true);
        assertFalse(onFire.getBoolean(zombie), "zombie should not catch fire in rain");
        assertEquals(zombie.getMaxHealth(), zombie.getHealth(), 0.0001, "rain should prevent daylight burn damage");
    }

    @Test
    void undeadMobsDoNotBurnInDaylightThunder() throws Exception {
        World world = new World(42L, "undead-thunder-daylight-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.weatherSystem().setWeather("thunder");
        Mob skeleton = new Mob(world, MobType.SKELETON, 8.5, 70, 8.5);

        for (int tick = 0; tick < 25; tick++) skeleton.tick();

        Field onFire = Mob.class.getDeclaredField("onFire");
        onFire.setAccessible(true);
        assertFalse(onFire.getBoolean(skeleton), "skeleton should not catch fire in thunder");
        assertEquals(skeleton.getMaxHealth(), skeleton.getHealth(), 0.0001, "thunder should prevent daylight burn damage");
    }
}
