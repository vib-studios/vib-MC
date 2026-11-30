package net.vibmc.world.gen.vanilla.feature;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.vibmc.world.World;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.gen.vanilla.structure.BlockStateResolver;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tag predicates must check real tag membership, not accept every block. */
class TagPredicateParityTest {
    private static WrappedBlockState state(String name) {
        WrappedBlockState state = BlockStateResolver.resolve(name, Collections.<String, String>emptyMap());
        if (state == null) throw new IllegalStateException("cannot resolve " + name);
        return state;
    }

    private static boolean matches(JsonElement predicate, String block) throws Exception {
        Method method = VanillaFeatureRegistry.class.getDeclaredMethod("matchesTarget",
                JsonElement.class, WrappedBlockState.class, int.class, World.class, int.class);
        method.setAccessible(true);
        World world = new World(1L, "tag-parity", null, WorldEnvironment.OVERWORLD);
        return (Boolean) method.invoke(null, predicate, state(block), 40, world, 0);
    }

    @Test
    void tagMatchOnlyAcceptsBlocksInTheTag() throws Exception {
        JsonElement predicate = JsonParser.parseString(
                "{\"predicate_type\":\"minecraft:tag_match\",\"tag\":\"minecraft:base_stone_overworld\"}");
        assertTrue(matches(predicate, "minecraft:stone"));
        assertTrue(matches(predicate, "minecraft:andesite"));
        assertFalse(matches(predicate, "minecraft:dirt"));
        assertFalse(matches(predicate, "minecraft:grass_block"));
        assertFalse(matches(predicate, "minecraft:oak_log"));
        assertFalse(matches(predicate, "minecraft:oak_leaves"));
        assertFalse(matches(predicate, "minecraft:gravel"));
    }

    @Test
    void hashTagReferenceAlsoChecksMembership() throws Exception {
        JsonElement predicate = JsonParser.parseString("\"#minecraft:base_stone_overworld\"");
        assertTrue(matches(predicate, "minecraft:deepslate"));
        assertFalse(matches(predicate, "minecraft:oak_leaves"));
    }

    private static boolean canReplace(String existing, String incoming, JsonElement target) throws Exception {
        Method method = VanillaFeatureRegistry.class.getDeclaredMethod("canReplace",
                World.class, int.class, WrappedBlockState.class, WrappedBlockState.class,
                JsonElement.class, boolean.class);
        method.setAccessible(true);
        World world = new World(1L, "replace-parity", null, WorldEnvironment.OVERWORLD);
        return (Boolean) method.invoke(null, world, 40, state(existing), state(incoming), target, false);
    }

    @Test
    void configuredTargetDoesNotOverwriteReplaceableBlocks() throws Exception {
        JsonElement stoneTarget = JsonParser.parseString("{\"blocks\":\"minecraft:stone\"}");
        assertTrue(canReplace("minecraft:stone", "minecraft:iron_ore", stoneTarget));
        assertFalse(canReplace("minecraft:water", "minecraft:iron_ore", stoneTarget));
        assertFalse(canReplace("minecraft:poppy", "minecraft:iron_ore", stoneTarget));
        assertFalse(canReplace("minecraft:air", "minecraft:iron_ore", stoneTarget));
        assertFalse(canReplace("minecraft:oak_leaves", "minecraft:iron_ore", stoneTarget));
    }

    @Test
    void untargetedFoliageCanGrowThroughFoliageButDirtCannot() throws Exception {
        assertTrue(canReplace("minecraft:oak_leaves", "minecraft:oak_leaves", null));
        assertFalse(canReplace("minecraft:oak_leaves", "minecraft:dirt", null));
        assertTrue(canReplace("minecraft:air", "minecraft:poppy", null));
    }
}
