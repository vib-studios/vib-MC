package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Decoration handling follows the vanilla replaceable tag, with no hardcoded block lists. */
class BlocksDecorationParityTest {
    private static final List<WrappedBlockState> REPLACEABLE_DECORATIONS = Arrays.asList(
            Blocks.state("vine"), Blocks.state("short_grass"), Blocks.state("fern"),
            Blocks.state("seagrass"), Blocks.state("dead_bush"));

    private static final List<WrappedBlockState> NON_REPLACEABLE_DECORATIONS = Arrays.asList(
            Blocks.state("cocoa"), Blocks.state("dandelion"), Blocks.state("poppy"));

    @Test
    void replaceableTagDecorationsAreReplaceableAndDoNotBlockMovement() {
        for (WrappedBlockState decoration : REPLACEABLE_DECORATIONS) {
            assertTrue(Blocks.inTag(decoration, BlockTags.REPLACEABLE), "expected replaceable: " + decoration);
            assertFalse(blocksMovement(decoration), "expected non-solid: " + decoration);
        }
    }

    @Test
    void decorationsOutsideTheTagAreNotReplaceableButStillDoNotBlockMovement() {
        for (WrappedBlockState decoration : NON_REPLACEABLE_DECORATIONS) {
            assertFalse(Blocks.inTag(decoration, BlockTags.REPLACEABLE), "unexpected tag member: " + decoration);
            assertFalse(blocksMovement(decoration), "expected non-blocking: " + decoration);
        }
    }

    @Test
    void treeTrunksAndLeavesStaySolid() {
        for (WrappedBlockState treeBlock : Arrays.asList(Blocks.state("jungle_log"), Blocks.state("jungle_leaves"),
                Blocks.state("acacia_log"), Blocks.state("acacia_leaves"))) {
            assertTrue(blocksMovement(treeBlock), "expected solid: " + treeBlock);
            assertFalse(Blocks.inTag(treeBlock, BlockTags.REPLACEABLE), "expected non-replaceable: " + treeBlock);
        }
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }
}
