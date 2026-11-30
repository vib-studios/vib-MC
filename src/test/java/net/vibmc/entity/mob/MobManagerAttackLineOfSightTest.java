package net.vibmc.entity.mob;

import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobManagerAttackLineOfSightTest {
    @Test
    void playerAttackIsBlockedBySolidWall() {
        World world = new World(42L, "mob-manager-los-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.setBlockAt(8, 70, 9, Blocks.state("stone"));
        world.setBlockAt(8, 71, 9, Blocks.state("stone"));

        MobManager manager = new MobManager();
        Mob zombie = manager.spawn(world, MobType.ZOMBIE, 8.5, 70.0, 10.0);
        assertNotNull(zombie, "mob spawn failed");

        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70.0, 8.5);
        world.addEntity(player);

        float before = zombie.getHealth();
        assertFalse(manager.attack(player, zombie.getEntityId()), "player hit a mob through a wall");
        assertEquals(before, zombie.getHealth(), "mob took damage through a wall");

        world.setBlockAt(8, 70, 9, Blocks.state("air"));
        world.setBlockAt(8, 71, 9, Blocks.state("air"));
        assertTrue(manager.attack(player, zombie.getEntityId()), "attack failed after the wall was cleared");
        assertTrue(zombie.getHealth() < before, "cleared wall still blocked a valid attack");
    }
}
