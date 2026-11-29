package net.vibmc.entity.mob;

import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobTest {
    @Test
    void requestedSurvivalMobsHaveVanillaShapedStatsAndDrops() {
        assertEquals(EntityTypes.BLAZE, MobType.BLAZE.entityType());
        assertEquals(20.0f, MobType.BLAZE.maxHealth());
        assertEquals(WorldEnvironment.NETHER, MobType.BLAZE.habitat());
        assertTrue(MobType.BLAZE.drops().stream().anyMatch(drop -> drop.item() == ItemTypes.BLAZE_ROD));

        assertEquals(EntityTypes.ENDERMAN, MobType.ENDERMAN.entityType());
        assertEquals(40.0f, MobType.ENDERMAN.maxHealth());
        assertEquals(MobType.Behavior.TELEPORT, MobType.ENDERMAN.behavior());
        assertTrue(MobType.ENDERMAN.drops().stream().anyMatch(drop -> drop.item() == ItemTypes.ENDER_PEARL));

        assertEquals(EntityTypes.ENDER_DRAGON, MobType.ENDER_DRAGON.entityType());
        assertEquals(200.0f, MobType.ENDER_DRAGON.maxHealth());
        assertEquals(WorldEnvironment.END, MobType.ENDER_DRAGON.habitat());
        assertEquals(MobType.Behavior.DRAGON, MobType.ENDER_DRAGON.behavior());
        assertTrue(MobType.ENDER_DRAGON.drops().stream().anyMatch(drop -> drop.item() == ItemTypes.DRAGON_HEAD));
    }

    @Test
    void mobNameLookupIsCaseAndSeparatorInsensitive() {
        assertSame(MobType.ENDER_DRAGON, MobType.byName("ender_dragon"));
        assertSame(MobType.ENDER_DRAGON, MobType.byName("Ender Dragon"));
        assertSame(MobType.BLAZE, MobType.byName("blaze"));
        assertSame(MobType.ENDERMAN, MobType.byName("enderman"));
    }

    @Test
    void lethalDamageKillsMobAndRemovesItFromTheWorld() {
        World world = new World(42L, "mob-death-test");
        Mob mob = new Mob(world, MobType.BLAZE, 8.5, 70, 8.5);
        world.addEntity(mob);

        assertTrue(mob.hurt(999.0f, null));

        assertFalse(mob.isAlive());
        assertEquals(0.0f, mob.getHealth());
        assertFalse(world.getEntities().contains(mob));
    }

    @Test
    void mobsCanTickWithoutAServerInstance() {
        World world = new World(42L, "mob-tick-test");
        for (MobType type : new MobType[]{MobType.BLAZE, MobType.ENDERMAN, MobType.ENDER_DRAGON}) {
            Mob mob = new Mob(world, type, 8.5, 70, 8.5);
            for (int tick = 0; tick < 10; tick++) mob.tick();
            assertTrue(mob.isAlive(), type.displayName() + " died while idling");
        }
    }

    @Test
    void naturalSpawningPlacesMobInAirAboveASolidFloor() {
        World world = new World(42L, "mob-spawn-position-test");
        MobManager manager = new MobManager();
        int x = 40;
        int z = 40;
        int y = world.findSafeSpawnY(x, z);

        Mob mob = manager.spawnAtSurface(world, MobType.ZOMBIE, x, z);

        assertNotNull(mob);
        assertEquals(x + 0.5, mob.getX());
        assertEquals(y, mob.getY());
        assertEquals(z + 0.5, mob.getZ());
        assertSame(mob, manager.getByEntityId(mob.getEntityId()));
        assertTrue(world.getEntities().contains(mob));
    }

    @Test
    void enderDragonSpawnsOnlyInTheEnd() {
        World overworld = new World(42L, "dragon-overworld-test");
        World end = new World(42L, "dragon-end-test", overworld.storage(), WorldEnvironment.END);
        MobManager manager = new MobManager();

        assertEquals(null, manager.spawnEnderDragon(overworld));
        Mob dragon = manager.spawnEnderDragon(end);
        assertNotNull(dragon);
        assertSame(MobType.ENDER_DRAGON, dragon.type());
        assertSame(dragon, manager.spawnEnderDragon(end));
    }

    @Test
    void skeletonsCarryABow() {
        assertSame(ItemTypes.BOW, MobType.SKELETON.mainHandItem());
        assertEquals(null, MobType.BLAZE.mainHandItem());
    }

    @Test
    void creeperPrimesItsFuseAtMeleeRange() throws Exception {
        World world = new World(42L, "creeper-fuse-test");
        Mob creeper = new Mob(world, MobType.CREEPER, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 10.0);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(creeper, player);
        Method attack = Mob.class.getDeclaredMethod("attack");
        attack.setAccessible(true);
        attack.invoke(creeper);

        Field fuse = Mob.class.getDeclaredField("explodeFuse");
        fuse.setAccessible(true);
        assertEquals(30, fuse.getInt(creeper));
    }

    @Test
    void mobsFallWhenTheFloorDisappears() {
        World world = new World(42L, "mob-gravity-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob mob = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);

        for (int tick = 0; tick < 5; tick++) mob.tick();
        assertEquals(70.0, mob.getY());

        world.setBlockAt(8, 69, 8, Blocks.state("air"));
        for (int tick = 0; tick < 10; tick++) mob.tick();
        assertTrue(mob.getY() < 69.0, "mob did not fall after its floor was removed");
    }

    @Test
    void mobsStepUpOneBlockObstacles() throws Exception {
        World world = new World(42L, "mob-step-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.setBlockAt(9, 69, 8, Blocks.state("stone"));
        world.setBlockAt(9, 70, 8, Blocks.state("stone"));
        Mob mob = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);

        Method moveHorizontal = Mob.class.getDeclaredMethod("moveHorizontal", double.class, double.class);
        moveHorizontal.setAccessible(true);
        moveHorizontal.invoke(mob, 0.8, 0.0);

        assertEquals(71.0, mob.getY());
        assertTrue(mob.getX() > 8.5, "mob did not move onto the step");
    }

    @Test
    void playerAttacksDamageMobsFromAuthoritativePositions() {
        World world = new World(42L, "mob-attack-test");
        MobManager manager = new MobManager();
        Mob zombie = manager.spawn(world, MobType.ZOMBIE, 8.5, 70, 10.0);
        ServerPlayer attacker = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        attacker.setPosition(8.5, 70, 8.5);

        float before = zombie.getHealth();
        assertTrue(manager.attack(attacker, zombie.getEntityId()));
        assertTrue(zombie.getHealth() < before, "attack did not damage the mob");
        assertFalse(manager.attack(attacker, Integer.MAX_VALUE), "missing entity id counted as a hit");
    }

    @Test
    void creeperFuseExplodesAndDamagesNearbyPlayer() throws Exception {
        World world = new World(42L, "creeper-explode-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob creeper = new Mob(world, MobType.CREEPER, 8.5, 70, 8.5);
        world.addEntity(creeper);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 9.5);
        world.addEntity(player);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(creeper, player);
        Method attack = Mob.class.getDeclaredMethod("attack");
        attack.setAccessible(true);
        attack.invoke(creeper);

        float before = player.getHealth();
        for (int tick = 0; tick < 31; tick++) creeper.tick();

        assertFalse(creeper.isAlive(), "creeper did not detonate when its fuse expired");
        assertTrue(player.getHealth() < before, "explosion did not hurt the nearby player");
    }

    @Test
    void skeletonsKeepFiringArrowsAtTheSameTarget() throws Exception {
        World world = new World(42L, "skeleton-repeat-fire-test");
        for (int floorX = 4; floorX <= 12; floorX++) {
            for (int floorZ = 4; floorZ <= 12; floorZ++) {
                world.setBlockAt(floorX, 100, floorZ, Blocks.state("stone"));
            }
        }
        Mob skeleton = new Mob(world, MobType.SKELETON, 8.5, 101, 8.5);
        world.addEntity(skeleton);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 101, 18.5);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(skeleton, player);
        Field thinkTimer = Mob.class.getDeclaredField("thinkTimer");
        thinkTimer.setAccessible(true);
        thinkTimer.setInt(skeleton, 1000);

        java.util.Set<MobProjectile> fired = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int tick = 0; tick < 70; tick++) {
            skeleton.tick();
            for (net.vibmc.entity.Entity entity : world.getEntities()) {
                if (entity instanceof MobProjectile) fired.add((MobProjectile) entity);
            }
        }

        assertTrue(fired.size() >= 3, "skeleton fired only " + fired.size() + " arrows in 70 ticks");
    }

    @Test
    void undeadMobsBurnAndTakeDamageInDaylight() throws Exception {
        World world = new World(42L, "undead-daylight-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);

        for (int tick = 0; tick < 25; tick++) zombie.tick();

        Field onFire = Mob.class.getDeclaredField("onFire");
        onFire.setAccessible(true);
        assertTrue(onFire.getBoolean(zombie), "zombie did not catch fire in daylight");
        assertTrue(zombie.getHealth() < zombie.getMaxHealth(), "daylight fire dealt no damage");
    }

    @Test
    void hurtPassiveAnimalsKeepFleeingFromThePlayer() throws Exception {
        World world = new World(42L, "passive-flee-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob sheep = new Mob(world, MobType.SHEEP, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(38.5, 70, 8.5);

        sheep.hurt(1.0f, player);
        double before = sheep.getX();
        Method move = Mob.class.getDeclaredMethod("move");
        move.setAccessible(true);
        move.invoke(sheep);

        assertTrue(sheep.getX() < before, "sheep stopped fleeing once the player was far away");
    }

    @Test
    void endermenAreNeutralUntilHitOrStaredAt() throws Exception {
        World world = new World(42L, "enderman-neutral-test");
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 18.5);
        player.setRotation(180.0f, (float) -Math.toDegrees(Math.atan2(0.93, 10.0)));

        Method looking = Mob.class.getDeclaredMethod("isLookingAtMe", ServerPlayer.class);
        looking.setAccessible(true);
        assertTrue((Boolean) looking.invoke(enderman, player), "eye contact was not detected");
        player.setRotation(0.0f, 0.0f);
        assertFalse((Boolean) looking.invoke(enderman, player), "looking away counted as eye contact");

        assertNull(enderman.target());
        enderman.hurt(1.0f, player);
        assertSame(player, enderman.target(), "hitting an enderman did not provoke it");
    }

    @Test
    void killedMobsDropVisibleItemEntities() {
        World world = new World(42L, "mob-item-drop-test");
        Mob cow = new Mob(world, MobType.COW, 8.5, 70, 8.5);
        world.addEntity(cow);
        ServerPlayer killer = new ServerPlayer(world, null, "Killer", UUID.randomUUID());
        killer.setPosition(8.5, 70, 9.5);

        assertTrue(cow.hurt(999.0f, killer));

        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity),
                "mob death did not create a dropped item");
    }

    @Test
    void sheepGrazeGrassDownToDirt() throws Exception {
        World world = new World(42L, "sheep-graze-test");
        world.setBlockAt(8, 69, 8, Blocks.state("grass_block"));
        Mob sheep = new Mob(world, MobType.SHEEP, 8.5, 70, 8.5);

        Field grazeTimer = Mob.class.getDeclaredField("grazeTimer");
        grazeTimer.setAccessible(true);
        grazeTimer.setInt(sheep, 0);
        sheep.setOnGround(true);
        Method graze = Mob.class.getDeclaredMethod("tickGraze");
        graze.setAccessible(true);
        graze.invoke(sheep);

        assertTrue(Blocks.same(world.getBlockAt(8, 69, 8), Blocks.state("dirt")),
                "grazing sheep did not turn grass into dirt");
    }

    @Test
    void mobsDoNotPhaseThroughSolidWalls() throws Exception {
        World world = new World(42L, "mob-wall-collision-test");
        for (int z = 6; z <= 11; z++) {
            world.setBlockAt(8, 69, z, Blocks.state("stone"));
            world.setBlockAt(9, 69, z, Blocks.state("stone"));
            world.setBlockAt(9, 70, z, Blocks.state("stone"));
            world.setBlockAt(9, 71, z, Blocks.state("stone"));
        }
        Mob mob = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);

        Method moveHorizontal = Mob.class.getDeclaredMethod("moveHorizontal", double.class, double.class);
        moveHorizontal.setAccessible(true);
        for (int i = 0; i < 30; i++) moveHorizontal.invoke(mob, 0.2, 0.0);

        assertTrue(mob.getX() < 8.75, "mob walked through a two-block wall: x=" + mob.getX());
        assertEquals(70.0, mob.getY(), "mob climbed a two-block wall");
    }

    @Test
    void endermenCannotFitThroughTwoBlockDoorways() throws Exception {
        World world = new World(42L, "enderman-door-collision-test");
        for (int x = 8; x <= 9; x++) {
            world.setBlockAt(x, 69, 8, Blocks.state("stone"));
        }
        // Two blocks of open space (y=70 and y=71) with a lintel at y=72.
        world.setBlockAt(9, 72, 8, Blocks.state("stone"));

        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        Method moveHorizontal = Mob.class.getDeclaredMethod("moveHorizontal", double.class, double.class);
        moveHorizontal.setAccessible(true);

        moveHorizontal.invoke(zombie, 1.0, 0.0);
        moveHorizontal.invoke(enderman, 1.0, 0.0);

        assertTrue(zombie.getX() > 9.4, "short mob could not use the doorway");
        assertTrue(enderman.getX() < 8.75,
                "three-block enderman squeezed through a two-block doorway: x=" + enderman.getX());
        assertEquals(70.0, enderman.getY(), "enderman climbed over the doorway lintel");
    }

    @Test
    void mobsMoveAtSurvivalPaceInsteadOfSprinting() throws Exception {
        World world = new World(42L, "mob-movement-pace-test");
        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(30.5, 70, 8.5);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(zombie, player);
        Method move = Mob.class.getDeclaredMethod("move");
        move.setAccessible(true);
        for (int tick = 0; tick < 20; tick++) move.invoke(zombie);

        double travelled = zombie.getX() - 8.5;
        assertTrue(travelled > 0.5, "mob did not chase its target");
        assertTrue(travelled <= 4.0, "mob moved too fast: " + travelled + " blocks in 20 ticks");
    }

    @Test
    void mobsWaitBetweenMeleeHits() throws Exception {
        World world = new World(42L, "mob-melee-cadence-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);
        world.addEntity(zombie);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 9.5);
        world.addEntity(player);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(zombie, player);
        Field thinkTimer = Mob.class.getDeclaredField("thinkTimer");
        thinkTimer.setAccessible(true);
        thinkTimer.setInt(zombie, 1000);

        int hits = 0;
        float previous = player.getHealth();
        for (int tick = 0; tick < 50; tick++) {
            zombie.tick();
            player.tick();
            if (player.getHealth() < previous) hits++;
            previous = player.getHealth();
        }

        assertTrue(hits >= 2, "zombie never landed repeated hits");
        assertTrue(hits <= 3, "zombie hit " + hits + " times in 50 ticks");
    }

    @Test
    void hurtPassiveAnimalsCalmDownAfterTheirPanicTimer() throws Exception {
        World world = new World(42L, "passive-calm-test");
        Mob sheep = new Mob(world, MobType.SHEEP, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(38.5, 70, 8.5);

        sheep.hurt(1.0f, player);
        Method passiveThreat = Mob.class.getDeclaredMethod("passiveThreat");
        passiveThreat.setAccessible(true);
        assertSame(player, passiveThreat.invoke(sheep), "hurt animal did not panic");

        Field fleeTicks = Mob.class.getDeclaredField("fleeTicks");
        fleeTicks.setAccessible(true);
        fleeTicks.setInt(sheep, 0);
        Field calmTicks = Mob.class.getDeclaredField("calmTicks");
        calmTicks.setAccessible(true);
        calmTicks.setInt(sheep, 100);

        assertNull(passiveThreat.invoke(sheep), "animal kept fleeing after its panic expired");
    }

    @Test
    @SuppressWarnings("unchecked")
    void mobsDespawnWhenNoPlayerRemainsNearEvenWithStaleViewers() throws Exception {
        World world = new World(42L, "mob-despawn-test");
        MobManager manager = new MobManager();
        Mob zombie = manager.spawn(world, MobType.ZOMBIE, 200.5, 70, 200.5);

        Field viewers = Mob.class.getDeclaredField("viewers");
        viewers.setAccessible(true);
        ((Set<UUID>) viewers.get(zombie)).add(UUID.randomUUID()); // player already left
        Field despawnTicks = Mob.class.getDeclaredField("despawnTicks");
        despawnTicks.setAccessible(true);
        despawnTicks.setInt(zombie, 401);
        Method updateVisibility = Mob.class.getDeclaredMethod("updateVisibility");
        updateVisibility.setAccessible(true);
        updateVisibility.invoke(zombie);

        assertFalse(zombie.isAlive(), "a stale viewer kept an unseen mob alive forever");
        assertFalse(world.getEntities().contains(zombie), "despawned mob stayed in the world");
        manager.tick();
        assertEquals(0, manager.size(), "despawned mob stayed in the manager");
    }

    @Test
    void unhurtPassiveAnimalsIgnorePlayersThatComeClose() throws Exception {
        World world = new World(42L, "passive-proximity-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob sheep = new Mob(world, MobType.SHEEP, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(13.5, 70, 8.5);
        world.addEntity(player);

        Method passiveThreat = Mob.class.getDeclaredMethod("passiveThreat");
        passiveThreat.setAccessible(true);
        assertNull(passiveThreat.invoke(sheep), "an unhurt animal fled from a nearby player");

        Field fleeTicks = Mob.class.getDeclaredField("fleeTicks");
        fleeTicks.setAccessible(true);
        assertEquals(0, fleeTicks.getInt(sheep), "proximity started a panic without damage");
    }

    @Test
    void solidWallsBlockMeleeAttacks() throws Exception {
        World world = new World(42L, "mob-los-melee-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.setBlockAt(8, 70, 9, Blocks.state("stone"));
        world.setBlockAt(8, 71, 9, Blocks.state("stone"));
        Mob zombie = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);
        world.addEntity(zombie);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 10.0);
        world.addEntity(player);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(zombie, player);
        Method attack = Mob.class.getDeclaredMethod("attack");
        attack.setAccessible(true);

        float before = player.getHealth();
        attack.invoke(zombie);
        assertEquals(before, player.getHealth(), "zombie melee damage passed through a wall");

        world.setBlockAt(8, 70, 9, Blocks.state("air"));
        world.setBlockAt(8, 71, 9, Blocks.state("air"));
        Field attackCooldown = Mob.class.getDeclaredField("attackCooldown");
        attackCooldown.setAccessible(true);
        attackCooldown.setInt(zombie, 0);
        attack.invoke(zombie);
        assertTrue(player.getHealth() < before, "melee did not work after the wall was removed");
    }

    @Test
    void solidWallsBlockExplosionsAndProjectiles() throws Exception {
        World world = new World(42L, "mob-los-area-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.setBlockAt(8, 71, 9, Blocks.state("stone"));
        Mob creeper = new Mob(world, MobType.CREEPER, 8.5, 70, 8.5);
        Mob shooter = new Mob(world, MobType.SKELETON, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 10.0);
        world.addEntity(player);

        Method explode = Mob.class.getDeclaredMethod("explode");
        explode.setAccessible(true);
        float before = player.getHealth();
        explode.invoke(creeper);
        assertEquals(before, player.getHealth(), "creeper explosion damage passed through a wall");

        // The blast clears its own radius; put the wall back for the projectile check.
        world.setBlockAt(8, 71, 9, Blocks.state("stone"));
        MobProjectile projectile = new MobProjectile(world, shooter, player,
                EntityTypes.ARROW, 4.0f);
        world.addEntity(projectile);
        for (int tick = 0; tick < 10; tick++) projectile.tick();
        assertEquals(before, player.getHealth(), "projectile passed through a wall");
    }

    @Test
    void endermenNeverAttackPlayersWhoDidNotProvokeThem() throws Exception {
        World world = new World(42L, "enderman-neutral-attack-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        world.addEntity(enderman);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 9.5);
        world.addEntity(player);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(enderman, player); // a stale target must not turn into an attack
        Method attack = Mob.class.getDeclaredMethod("attack");
        attack.setAccessible(true);

        float before = player.getHealth();
        attack.invoke(enderman);
        assertFalse(enderman.isProvoked(), "an unprovoked enderman became angry without a trigger");
        assertEquals(before, player.getHealth(), "unprovoked enderman hit a player");
    }

    @Test
    void endermenForgetTheirProvokerBeforeTargetingSomeoneElse() throws Exception {
        World world = new World(42L, "enderman-forget-test");
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        ServerPlayer provoker = new ServerPlayer(world, null, "Provoker", UUID.randomUUID());
        provoker.setPosition(8.5, 70, 18.5);
        provoker.setRotation(180.0f, (float) -Math.toDegrees(Math.atan2(0.93, 10.0)));
        world.addEntity(provoker);

        Method updateTarget = Mob.class.getDeclaredMethod("updateTarget");
        updateTarget.setAccessible(true);
        updateTarget.invoke(enderman);
        assertTrue(enderman.isProvoked(), "eye contact did not provoke the enderman");
        assertSame(provoker, enderman.target(), "enderman did not target the player who looked at it");

        ServerPlayer bystander = new ServerPlayer(world, null, "Bystander", UUID.randomUUID());
        bystander.setPosition(8.5, 70, 9.5);
        bystander.setRotation(0.0f, 0.0f);
        world.addEntity(bystander);
        provoker.setPosition(8.5, 70, 200.5);

        Field thinkTimer = Mob.class.getDeclaredField("thinkTimer");
        thinkTimer.setAccessible(true);
        thinkTimer.setInt(enderman, 0);
        updateTarget.invoke(enderman);

        assertFalse(enderman.isProvoked(), "enderman stayed angry after its provoker left");
        assertNull(enderman.target(), "enderman retargeted an unprovoked bystander");
    }

    @Test
    void endermanEyeContactRequiresTheCrosshairToHitTheEyes() throws Exception {
        World world = new World(42L, "enderman-eye-contact-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        world.addEntity(enderman);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 12.5);
        world.addEntity(player);

        Method updateTarget = Mob.class.getDeclaredMethod("updateTarget");
        updateTarget.setAccessible(true);
        Field thinkTimer = Mob.class.getDeclaredField("thinkTimer");
        thinkTimer.setAccessible(true);

        // Looking at the torso four blocks away is not eye contact.
        player.setRotation(180.0f, (float) Math.toDegrees(Math.atan2(0.42, 4.0)));
        thinkTimer.setInt(enderman, 0);
        updateTarget.invoke(enderman);
        assertFalse(enderman.isProvoked(), "looking at an enderman's body provoked it");

        // Looking precisely at the eyes from the same spot does provoke it.
        player.setRotation(180.0f, (float) -Math.toDegrees(Math.atan2(0.93, 4.0)));
        thinkTimer.setInt(enderman, 0);
        updateTarget.invoke(enderman);
        assertTrue(enderman.isProvoked(), "precise eye contact did not provoke the enderman");
        assertSame(player, enderman.target(), "enderman targeted a different player");
    }

    @Test
    void creeperExplosionsBreakBlocksAndKnockPlayersBack() throws Exception {
        World world = new World(42L, "creeper-explosion-world-test");
        for (int z = 8; z <= 12; z++) world.setBlockAt(8, 69, z, Blocks.state("stone"));
        world.setBlockAt(9, 69, 8, Blocks.state("stone"));
        world.setBlockAt(9, 70, 8, Blocks.state("stone"));
        Mob creeper = new Mob(world, MobType.CREEPER, 8.5, 70, 8.5);
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 10.0);
        world.addEntity(player);

        Method explode = Mob.class.getDeclaredMethod("explode");
        explode.setAccessible(true);
        float beforeHealth = player.getHealth();
        double beforeZ = player.getZ();

        explode.invoke(creeper);

        assertTrue(Blocks.same(world.getBlockAt(9, 70, 8), Blocks.state("air")),
                "explosion left a block standing inside its radius");
        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity),
                "explosion destroyed blocks without dropping anything");
        assertTrue(player.getHealth() < beforeHealth, "explosion did not damage the player");
        assertTrue(player.getZ() > beforeZ + 0.1, "explosion did not knock the player away");
    }

    @Test
    void explodingCreepersDropLoot() throws Exception {
        World world = new World(42L, "creeper-explosion-loot-test");
        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(38.5, 70, 38.5);
        world.addEntity(player);

        Field killer = Mob.class.getDeclaredField("killer");
        killer.setAccessible(true);
        Field fuse = Mob.class.getDeclaredField("explodeFuse");
        fuse.setAccessible(true);
        boolean dropped = false;
        for (int attempt = 0; attempt < 20 && !dropped; attempt++) {
            Mob creeper = new Mob(world, MobType.CREEPER, 8.5 + attempt, 70, 8.5);
            killer.set(creeper, player);
            fuse.setInt(creeper, 1);
            creeper.tick();
            dropped = world.getEntities().stream()
                    .anyMatch(entity -> entity instanceof ItemEntity
                            && ((ItemEntity) entity).stack().getType() == ItemTypes.GUNPOWDER);
        }
        assertTrue(dropped, "a primed creeper never dropped gunpowder when it exploded");
    }

    @Test
    void mobsDropLootEvenWhenNoPlayerKilledThem() {
        World world = new World(42L, "mob-loot-no-killer-test");
        Mob cow = new Mob(world, MobType.COW, 8.5, 70, 8.5);
        world.addEntity(cow);

        cow.die();

        assertTrue(world.getEntities().stream().anyMatch(entity -> entity instanceof ItemEntity),
                "a mob that died without a player killer dropped nothing");
    }

    @Test
    void endermenAreHurtByRainAndWater() throws Exception {
        Method updateEnvironment = Mob.class.getDeclaredMethod("updateEnvironment");
        updateEnvironment.setAccessible(true);

        World rainWorld = new World(42L, "enderman-rain-test");
        rainWorld.weatherSystem().setWeather("rain");
        rainWorld.setBlockAt(8, 99, 8, Blocks.state("stone"));
        Mob rainedOn = new Mob(rainWorld, MobType.ENDERMAN, 8.5, 100, 8.5);
        float rainBefore = rainedOn.getHealth();
        for (int tick = 0; tick < 25; tick++) updateEnvironment.invoke(rainedOn);
        assertTrue(rainedOn.getHealth() < rainBefore, "rain did not hurt the enderman");

        World waterWorld = new World(42L, "enderman-water-test");
        Mob submerged = new Mob(waterWorld, MobType.ENDERMAN, 8.5, 70, 8.5);
        waterWorld.setBlockAt(8, 70, 8, Blocks.state("water"));
        float waterBefore = submerged.getHealth();
        for (int tick = 0; tick < 25; tick++) updateEnvironment.invoke(submerged);
        assertTrue(submerged.getHealth() < waterBefore, "water did not hurt the enderman");
    }

    @Test
    void endermanKilledByWaterDiesWithoutContinuingTickActions() throws Exception {
        World world = new World(42L, "enderman-water-death-tick-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        world.setBlockAt(8, 70, 8, Blocks.state("water"));
        Mob enderman = new Mob(world, MobType.ENDERMAN, 8.5, 70, 8.5);
        enderman.setHealth(1.0f);
        world.addEntity(enderman);

        ServerPlayer player = new ServerPlayer(world, null, "Tester", UUID.randomUUID());
        player.setPosition(8.5, 70, 9.5);
        world.addEntity(player);

        Field target = Mob.class.getDeclaredField("target");
        target.setAccessible(true);
        target.set(enderman, player);
        Field provoked = Mob.class.getDeclaredField("provoked");
        provoked.setAccessible(true);
        provoked.setBoolean(enderman, true);
        Field provoker = Mob.class.getDeclaredField("provoker");
        provoker.setAccessible(true);
        provoker.set(enderman, player);
        Field attackCooldown = Mob.class.getDeclaredField("attackCooldown");
        attackCooldown.setAccessible(true);
        attackCooldown.setInt(enderman, 0);
        // Endermen only take environmental damage every 20 ticks (vanilla's ~1 HP per half
        // second). Prime that timer so the very first tick is lethal; otherwise the enderman
        // is alive and legitimately attacks before the water finally kills it, which would
        // turn this into a test of attack cadence rather than of post-death tick actions.
        Field environmentDamageTimer = Mob.class.getDeclaredField("environmentDamageTimer");
        environmentDamageTimer.setAccessible(true);
        environmentDamageTimer.setInt(enderman, 19);

        float playerHealthBefore = player.getHealth();
        double xBefore = enderman.getX();
        double zBefore = enderman.getZ();
        for (int tick = 0; tick < 25; tick++) {
            enderman.tick();
            if (!enderman.isAlive()) break;
        }

        assertFalse(enderman.isAlive(), "enderman should die from water damage");
        assertEquals(playerHealthBefore, player.getHealth(),
                "dead enderman continued tick actions and attacked after environmental death");
        assertEquals(xBefore, enderman.getX(), 0.0001, "dead enderman moved after environmental death");
        assertEquals(zBefore, enderman.getZ(), 0.0001, "dead enderman moved after environmental death");
        assertFalse(world.getEntities().contains(enderman), "dead enderman remained in world");
    }

    @Test
    void projectileTickAndSendWithNullUserPlayerDoesNotThrow() throws Exception {
        World world = new World(42L, "projectile-null-user-test");
        world.setBlockAt(8, 69, 8, Blocks.state("stone"));
        Mob shooter = new Mob(world, MobType.SKELETON, 8.5, 70, 8.5);
        world.addEntity(shooter);
        ServerPlayer target = new ServerPlayer(world, null, "Target", UUID.randomUUID());
        target.setPosition(8.5, 70, 12.5);
        world.addEntity(target);

        ServerPlayer viewer = new ServerPlayer(world, null, "Viewer", UUID.randomUUID());
        viewer.setPosition(8.5, 70, 10.5);

        net.vibmc.player.PlayerManager pm = new net.vibmc.player.PlayerManager();
        Field playersField = net.vibmc.player.PlayerManager.class.getDeclaredField("players");
        playersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        java.util.Map<UUID, ServerPlayer> players = (java.util.Map<UUID, ServerPlayer>) playersField.get(pm);
        players.put(viewer.getUuid(), viewer);

        net.vibmc.server.VibMC previous = net.vibmc.server.VibMC.getInstance();
        net.vibmc.server.VibMC server = allocateVibMC(pm);
        setVibMCInstance(server);
        try {
            MobProjectile projectile = new MobProjectile(world, shooter, target,
                    EntityTypes.ARROW, 4.0f);
            world.addEntity(projectile);

            assertDoesNotThrow(() -> MobProjectile.spawnToViewers(projectile));
            assertDoesNotThrow(projectile::tick);
            assertDoesNotThrow(projectile::onDeath);
        } finally {
            setVibMCInstance(previous);
        }
    }

    @Test
    void mobResetsBroadcastBaselineWhenFirstViewerAppears() throws Exception {
        World world = new World(42L, "mob-baseline-reset");
        Mob mob = new Mob(world, MobType.ZOMBIE, 8.5, 70, 8.5);
        world.addEntity(mob);

        // Move while unseen; stale baseline would cause a large relative move on first view.
        mob.setPosition(20.5, 70, 20.5);

        ServerPlayer viewer = new ServerPlayer(world, null, "Viewer", UUID.randomUUID());
        viewer.setPosition(20.5, 70, 21.5);
        world.addEntity(viewer);

        Field viewersField = Mob.class.getDeclaredField("viewers");
        viewersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<UUID> viewers = (Set<UUID>) viewersField.get(mob);

        Method updateVisibility = Mob.class.getDeclaredMethod("updateVisibility", java.util.List.class);
        updateVisibility.setAccessible(true);
        updateVisibility.invoke(mob, java.util.Collections.singletonList(viewer));

        // Null-user viewer is not spawned, so simulate a real viewer add by calling reset baseline path:
        // Add a fake viewer id and ensure broadcastMovement uses current position after reset.
        viewers.clear();
        Field lastX = Mob.class.getDeclaredField("lastBroadcastX");
        Field lastY = Mob.class.getDeclaredField("lastBroadcastY");
        Field lastZ = Mob.class.getDeclaredField("lastBroadcastZ");
        lastX.setAccessible(true); lastY.setAccessible(true); lastZ.setAccessible(true);
        lastX.setDouble(mob, 8.5); lastY.setDouble(mob, 70.0); lastZ.setDouble(mob, 8.5);

        Method reset = Mob.class.getDeclaredMethod("resetBroadcastBaseline");
        reset.setAccessible(true);
        reset.invoke(mob);

        assertEquals(mob.getX(), lastX.getDouble(mob), 0.0001);
        assertEquals(mob.getY(), lastY.getDouble(mob), 0.0001);
        assertEquals(mob.getZ(), lastZ.getDouble(mob), 0.0001);
    }

    @Test
    void projectileRemovesStaleViewerWhenPlayerLeavesWorld() throws Exception {
        World world = new World(42L, "projectile-stale-viewer");
        World other = new World(43L, "projectile-other-world");
        Mob shooter = new Mob(world, MobType.SKELETON, 8.5, 70, 8.5);
        ServerPlayer target = new ServerPlayer(world, null, "Target", UUID.randomUUID());
        target.setPosition(8.5, 70, 12.5);
        world.addEntity(shooter);
        world.addEntity(target);
        MobProjectile projectile = new MobProjectile(world, shooter, target, EntityTypes.ARROW, 4.0f);
        world.addEntity(projectile);

        ServerPlayer viewer = new ServerPlayer(world, null, "Viewer", UUID.randomUUID());
        viewer.setPosition(8.5, 70, 9.0);
        world.addEntity(viewer);

        Field viewersField = MobProjectile.class.getDeclaredField("viewers");
        viewersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<UUID> viewers = (Set<UUID>) viewersField.get(projectile);
        viewers.add(viewer.getUuid());

        viewer.setWorld(other);
        Method updateVisibility = MobProjectile.class.getDeclaredMethod("updateVisibility");
        updateVisibility.setAccessible(true);
        updateVisibility.invoke(projectile);

        assertFalse(viewers.contains(viewer.getUuid()), "stale projectile viewer should be removed");
    }

    @Test
    void enderPearlRemovesStaleViewerWhenPlayerLeavesWorld() throws Exception {
        World world = new World(42L, "pearl-stale-viewer");
        World other = new World(43L, "pearl-other-world");
        ServerPlayer owner = new ServerPlayer(world, null, "Owner", UUID.randomUUID());
        owner.setPosition(8.5, 70, 8.5);
        world.addEntity(owner);
        EnderPearlEntity pearl = new EnderPearlEntity(world, owner, 0f, 0f);
        world.addEntity(pearl);

        ServerPlayer viewer = new ServerPlayer(world, null, "Viewer", UUID.randomUUID());
        viewer.setPosition(8.5, 70, 9.0);
        world.addEntity(viewer);

        Field viewersField = EnderPearlEntity.class.getDeclaredField("viewers");
        viewersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<UUID> viewers = (Set<UUID>) viewersField.get(pearl);
        viewers.add(viewer.getUuid());

        viewer.setWorld(other);
        Method updateVisibility = EnderPearlEntity.class.getDeclaredMethod("updateVisibility");
        updateVisibility.setAccessible(true);
        updateVisibility.invoke(pearl);

        assertFalse(viewers.contains(viewer.getUuid()), "stale ender pearl viewer should be removed");
    }

    private static net.vibmc.server.VibMC allocateVibMC(net.vibmc.player.PlayerManager playerManager) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field f = unsafeClass.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        net.vibmc.server.VibMC server = (net.vibmc.server.VibMC) allocateInstance.invoke(unsafe, net.vibmc.server.VibMC.class);
        Field pmField = net.vibmc.server.VibMC.class.getDeclaredField("playerManager");
        pmField.setAccessible(true);
        pmField.set(server, playerManager);
        return server;
    }

    private static void setVibMCInstance(net.vibmc.server.VibMC server) throws Exception {
        Field instance = net.vibmc.server.VibMC.class.getDeclaredField("instance");
        instance.setAccessible(true);
        instance.set(null, server);
    }
}
