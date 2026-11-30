package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import net.vibmc.network.packetevents.PacketEventsStateMappings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Semantic helpers must follow vanilla tags instead of hand-maintained StateType lists. */
class BlockTagSemanticsTest {
    private static WrappedBlockState state(StateType type) {
        return WrappedBlockState.getDefaultState(PacketEventsStateMappings.STATE_VERSION, type);
    }

    @Test
    void flowersFollowTheVanillaTag() {
        BlockTags flowers = BlockTags.getByName("flowers");
        assertNotNull(flowers);
        for (StateType type : flowers.getStates()) {
            assertTrue(Blocks.inTag(state(type), BlockTags.FLOWERS), type.getName().toString());
        }
        assertFalse(Blocks.inTag(Blocks.state("stone"), BlockTags.FLOWERS));
    }

    @Test
    void saplingsFollowTheVanillaTag() {
        BlockTags saplings = BlockTags.getByName("saplings");
        assertNotNull(saplings);
        for (StateType type : saplings.getStates()) {
            assertTrue(Blocks.inTag(state(type), BlockTags.SAPLINGS), type.getName().toString());
        }
        assertFalse(Blocks.inTag(Blocks.state("oak_log"), BlockTags.SAPLINGS));
    }

    @Test
    void logsAndLeavesFollowTheirVanillaTags() {
        for (String tagName : new String[]{"logs", "leaves"}) {
            BlockTags tag = BlockTags.getByName(tagName);
            assertNotNull(tag);
            for (StateType type : tag.getStates()) {
                WrappedBlockState value = state(type);
                if ("logs".equals(tagName)) assertTrue(Blocks.inTag(value, BlockTags.LOGS), type.getName().toString());
                else assertTrue(Blocks.inTag(value, BlockTags.LEAVES), type.getName().toString());
            }
        }
        assertFalse(Blocks.inTag(Blocks.state("stone"), BlockTags.LOGS));
        assertFalse(Blocks.inTag(Blocks.state("stone"), BlockTags.LEAVES));
    }

    @Test
    void replaceableFollowsOnlyTheVanillaTag() {
        BlockTags replaceable = BlockTags.getByName("replaceable");
        assertNotNull(replaceable);
        for (StateType type : replaceable.getStates()) {
            assertTrue(Blocks.inTag(state(type), BlockTags.REPLACEABLE), type.getName().toString());
        }
        assertFalse(Blocks.inTag(Blocks.state("poppy"), BlockTags.REPLACEABLE));
        assertFalse(Blocks.inTag(Blocks.state("cocoa"), BlockTags.REPLACEABLE));
        assertFalse(Blocks.inTag(Blocks.state("oak_sapling"), BlockTags.REPLACEABLE));
        assertFalse(Blocks.inTag(Blocks.state("stone"), BlockTags.REPLACEABLE));
    }

    @Test
    void gravityUsesTheSandTagAndGravel() {
        BlockTags sand = BlockTags.getByName("sand");
        assertNotNull(sand);
        for (StateType type : sand.getStates()) {
            assertTrue((Blocks.inTag(state(type), BlockTags.SAND) || Blocks.isNamed(state(type), "gravel")), type.getName().toString());
        }
        assertTrue((Blocks.inTag(Blocks.state("gravel"), BlockTags.SAND) || Blocks.isNamed(Blocks.state("gravel"), "gravel")));
        assertFalse((Blocks.inTag(Blocks.state("stone"), BlockTags.SAND) || Blocks.isNamed(Blocks.state("stone"), "gravel")));
    }

    @Test
    void namedLookupComparesResourcePaths() {
        assertTrue(Blocks.isNamed(Blocks.state("oak_log"), "oak_log"));
        assertTrue(Blocks.isNamed(Blocks.state("oak_log"), "minecraft:oak_log"));
        assertFalse(Blocks.isNamed(Blocks.state("oak_log"), "birch_log"));
    }
}
